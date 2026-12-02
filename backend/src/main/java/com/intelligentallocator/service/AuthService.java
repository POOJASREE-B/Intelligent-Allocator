package com.intelligentallocator.service;

import com.intelligentallocator.config.AppProperties;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.PasswordResetToken;
import com.intelligentallocator.domain.RefreshToken;
import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.AuthDtos.ChangePasswordIn;
import com.intelligentallocator.dto.AuthDtos.ForgotPasswordIn;
import com.intelligentallocator.dto.AuthDtos.LoginIn;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.AuthDtos.RefreshIn;
import com.intelligentallocator.dto.AuthDtos.RegisterIn;
import com.intelligentallocator.dto.AuthDtos.ResetPasswordIn;
import com.intelligentallocator.dto.AuthDtos.TokenOut;
import com.intelligentallocator.dto.AuthDtos.UserOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.EmployeeProfileRepository;
import com.intelligentallocator.repository.PasswordResetTokenRepository;
import com.intelligentallocator.repository.RefreshTokenRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.util.Hashes;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account lifecycle. Behaviour matches the API the web app already speaks: the same messages, the same status codes, and the
 * {@code X-MFA-Required} header when a second step is needed.
 *
 * Methods that refuse a request on purpose declare {@code noRollbackFor = ApiException.class}: the failure counters live in their own
 * transactions (see {@link AuthThrottle}), and the few writes that must survive a refusal (reuse detection) are made in this one.
 */
@Service
public class AuthService {
    static final String FORGOT_REPLY = "If that email belongs to an account, a reset link is on its way. It works once and expires soon.";

    private final UserRepository users;
    private final EmployeeProfileRepository profiles;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    private final AuthThrottle throttle;
    private final MfaService mfa;
    private final AuditService audit;
    private final MailService mail;
    private final AppProperties props;
    /** Verified against when the email is unknown, so "no such account" and "wrong password" take the same time. */
    private final String dummyHash;

    public AuthService(UserRepository users, EmployeeProfileRepository profiles, RefreshTokenRepository refreshTokens, PasswordResetTokenRepository resetTokens,
                       PasswordEncoder encoder, TokenService tokens, AuthThrottle throttle, MfaService mfa, AuditService audit, MailService mail, AppProperties props) {
        this.users = users;
        this.profiles = profiles;
        this.refreshTokens = refreshTokens;
        this.resetTokens = resetTokens;
        this.encoder = encoder;
        this.tokens = tokens;
        this.throttle = throttle;
        this.mfa = mfa;
        this.audit = audit;
        this.mail = mail;
        this.props = props;
        this.dummyHash = encoder.encode(Hashes.randomToken(16));
    }

    private static LocalDateTime now() { return LocalDateTime.now(ZoneOffset.UTC); }

    private static String normalise(String email) { return email.trim().toLowerCase(Locale.ROOT); }

    // ----------------------------------------------------------------------------------------------- register
    @Transactional
    public TokenOut register(RegisterIn in) {
        in.validate();
        PasswordPolicy.require(in.password());
        String email = normalise(in.email());
        String key = AuthThrottle.key("register", null);
        if (throttle.attempts(key, AuthThrottle.REGISTER_WINDOW) >= AuthThrottle.MAX_REGISTRATIONS) {
            throw ApiException.tooMany("Too many accounts created from this connection. Please try again later.");
        }
        if (users.existsByEmail(email)) throw ApiException.conflict("An account with this email already exists");
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(in.password()));
        user.setRole(Role.valueOf(in.role()));
        user.setFullName(in.fullName());
        user.setCompany(user.getRole() == Role.EMPLOYER && in.company() != null && !in.company().isBlank() ? in.company() : null);
        try {
            users.saveAndFlush(user);                        // two sign-ups with one email at the same instant: the unique index decides
            if (user.getRole() == Role.EMPLOYEE) {
                EmployeeProfile profile = new EmployeeProfile();
                profile.setUserId(user.getId());
                profiles.saveAndFlush(profile);
            }
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("An account with this email already exists");
        }
        throttle.record(key);
        audit.action("auth.register").actor(user).detail("role", user.getRole().name()).write();
        return tokens.issue(user);
    }

    // ----------------------------------------------------------------------------------------------- login
    @Transactional(noRollbackFor = ApiException.class)
    public TokenOut login(LoginIn in) {
        String email = normalise(in.email());
        String key = AuthThrottle.key("login", email);
        String accountKey = AuthThrottle.accountKey(email);
        if (throttle.attempts(key, AuthThrottle.WINDOW) >= AuthThrottle.MAX_FAILURES) {
            audit.action("auth.login").actorEmail(email).outcome("denied").detail("reason", "throttled").write();
            throw ApiException.tooMany("Too many failed sign-in attempts. Please wait a few minutes.");
        }
        if (throttle.attempts(accountKey, AuthThrottle.ACCOUNT_WINDOW) >= AuthThrottle.MAX_ACCOUNT_FAILURES) {
            audit.action("auth.login").actorEmail(email).outcome("denied").detail("reason", "account throttled").write();
            throw ApiException.tooMany("Too many failed sign-in attempts. Please wait a few minutes.");
        }
        User user = users.findByEmail(email).orElse(null);
        boolean valid = encoder.matches(in.password(), user != null ? user.getPasswordHash() : dummyHash);
        if (!valid || user == null || !user.isActive()) {
            throttle.record(key);
            throttle.record(accountKey);
            audit.action("auth.login").actorEmail(email).outcome("failed")
                .detail("reason", user == null || !valid ? "bad credentials" : "inactive").write();
            throw ApiException.unauthorized("Incorrect email or password");
        }
        if (mfa.enabled(user)) {
            if (in.otp() == null || in.otp().isBlank()) {   // the password was right, so only now is it safe to reveal that a second step exists
                throw ApiException.unauthorized("Enter the 6-digit code from your authenticator app, or a recovery code.").header("X-MFA-Required", "true");
            }
            if (!mfa.verifyLoginCode(user, in.otp())) {
                throttle.record(key);
                throttle.record(accountKey);
                audit.action("auth.login").actor(user).outcome("failed").detail("reason", "bad two-factor code").write();
                throw ApiException.unauthorized("That code is not correct.").header("X-MFA-Required", "true");
            }
        }
        throttle.clear(key);
        throttle.clear(accountKey);
        if (encoder.upgradeEncoding(user.getPasswordHash())) user.setPasswordHash(encoder.encode(in.password()));
        user.setLastLoginAt(now());
        audit.ok("auth.login", user);
        return tokens.issue(user);
    }

    // ----------------------------------------------------------------------------------------------- refresh / logout
    /** Rotates the refresh token. Presenting one that was already used is treated as theft: every session of that person ends. */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenOut refresh(RefreshIn in) {
        ApiException invalid = ApiException.unauthorized("Session expired, please sign in again");
        RefreshToken stored = refreshTokens.lockByHash(Hashes.sha256(in.refreshToken())).orElseThrow(() -> invalid);
        if (stored.isRevoked()) {
            refreshTokens.revokeAllOf(stored.getUserId());
            audit.action("auth.refresh_token_reuse").outcome("denied").target("user", stored.getUserId())
                .detail("effect", "all sessions of this user were revoked").write();
            throw invalid;
        }
        User user = users.findById(stored.getUserId()).orElse(null);
        if (stored.getExpiresAt().isBefore(now()) || user == null || !user.isActive()) throw invalid;
        stored.setRevoked(true);
        refreshTokens.flush();
        return tokens.issue(user);
    }

    @Transactional
    public MessageOut logout(RefreshIn in) {
        refreshTokens.revokeByHash(Hashes.sha256(in.refreshToken()));
        audit.action("auth.logout").write();
        return new MessageOut("Signed out");
    }

    // ----------------------------------------------------------------------------------------------- me / password
    @Transactional(readOnly = true)
    public UserOut me(AuthUser me) {
        User u = users.findById(me.id()).orElseThrow(() -> ApiException.unauthorized("Not authenticated"));
        return new UserOut(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.getCompany());
    }

    /** Needs the current password. Signs every other device out and returns fresh tokens for this one. */
    @Transactional(noRollbackFor = ApiException.class)
    public TokenOut changePassword(AuthUser me, ChangePasswordIn in) {
        User user = users.findById(me.id()).orElseThrow(() -> ApiException.unauthorized("Not authenticated"));
        String key = AuthThrottle.key("login", user.getEmail());
        if (throttle.attempts(key, AuthThrottle.WINDOW) >= AuthThrottle.MAX_FAILURES) throw ApiException.tooMany("Too many failed attempts. Please wait a few minutes.");
        if (!encoder.matches(in.currentPassword(), user.getPasswordHash())) {
            throttle.record(key);
            audit.action("auth.password_change").actor(user).outcome("failed").detail("reason", "wrong current password").write();
            throw ApiException.forbidden("The current password is not correct");
        }
        PasswordPolicy.require(in.newPassword());
        if (encoder.matches(in.newPassword(), user.getPasswordHash())) throw ApiException.unprocessable("Choose a password you have not used just now");
        tokens.endAllSessions(user);
        user.setPasswordHash(encoder.encode(in.newPassword()));
        user.setPasswordChangedAt(now());
        audit.ok("auth.password_change", user);
        return tokens.issue(user);
    }

    @Transactional
    public TokenOut logoutEverywhere(AuthUser me) {
        User user = users.findById(me.id()).orElseThrow(() -> ApiException.unauthorized("Not authenticated"));
        tokens.endAllSessions(user);
        audit.ok("auth.logout_all", user);
        return tokens.issue(user);
    }

    // ----------------------------------------------------------------------------------------------- password reset
    /** The answer is the same whether or not the address has an account, so this cannot be used to find out who is registered. */
    @Transactional
    public MessageOut forgotPassword(ForgotPasswordIn in) {
        String email = normalise(in.email());
        String key = AuthThrottle.key("forgot", email);
        if (throttle.attempts(key, AuthThrottle.RESET_WINDOW) >= AuthThrottle.MAX_RESET_REQUESTS) return new MessageOut(FORGOT_REPLY);
        throttle.record(key);
        User user = users.findByEmail(email).orElse(null);
        if (user != null && user.isActive()) {
            resetTokens.expireOutstanding(user.getId(), now());                   // an older, unused link stops working
            String raw = Hashes.randomToken(32);
            PasswordResetToken row = new PasswordResetToken();
            row.setUserId(user.getId());
            row.setTokenHash(Hashes.sha256(raw));
            row.setExpiresAt(now().plusMinutes(props.jwt().resetTokenMinutes()));
            resetTokens.save(row);
            String link = props.publicUrl().replaceAll("/+$", "") + "/reset-password#token=" + raw;
            mail.send(user.getEmail(), "Reset your Intelligent Allocator password",
                "Someone asked to reset the password for this account.\n\nOpen this link to choose a new one (it works once and expires in "
                    + props.jwt().resetTokenMinutes() + " minutes):\n" + link + "\n\nIf this was not you, ignore this message; your password has not changed.");
            audit.ok("auth.password_reset_requested", user);
        } else {
            audit.action("auth.password_reset_requested").actorEmail(email).outcome("denied").detail("reason", "no active account").write();
        }
        return new MessageOut(FORGOT_REPLY);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public MessageOut resetPassword(ResetPasswordIn in) {
        ApiException invalid = ApiException.badRequest("This reset link is not valid any more. Ask for a new one.");
        String key = AuthThrottle.key("reset", null);
        if (throttle.attempts(key, AuthThrottle.RESET_WINDOW) >= 20) throw ApiException.tooMany("Too many attempts. Please try again later.");
        PasswordResetToken row = resetTokens.lockByHash(Hashes.sha256(in.token())).orElse(null);
        if (row == null || row.getUsedAt() != null || row.getExpiresAt().isBefore(now())) {
            throttle.record(key);
            throw invalid;
        }
        User user = users.findById(row.getUserId()).orElse(null);
        if (user == null || !user.isActive()) throw invalid;
        PasswordPolicy.require(in.password());
        row.setUsedAt(now());
        tokens.endAllSessions(user);
        user.setPasswordHash(encoder.encode(in.password()));
        user.setPasswordChangedAt(now());
        audit.ok("auth.password_reset_completed", user);
        return new MessageOut("Your password has been changed. Sign in with the new one.");
    }
}
