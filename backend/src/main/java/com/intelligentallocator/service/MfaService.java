package com.intelligentallocator.service;

import com.intelligentallocator.domain.MfaRecoveryCode;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.AuthDtos.MfaEnabledOut;
import com.intelligentallocator.dto.AuthDtos.MfaSetupOut;
import com.intelligentallocator.dto.AuthDtos.MfaStatus;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.MfaRecoveryCodeRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.security.JwtService;
import com.intelligentallocator.util.Hashes;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import com.intelligentallocator.security.Vault;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Two-factor authentication: time-based one-time passwords (RFC 6238: HMAC-SHA1, 6 digits, 30 s - every authenticator app supports it)
 * plus single-use recovery codes. Java standard library only.
 *
 * Design choices and limits: the shared secret is stored encrypted (AES-256-GCM, key derived from the server secret), so a database copy
 * alone does not reveal it. A code is accepted for the current 30 s step and one either side, and never twice (the last accepted step is
 * stored). Recovery codes are random 64-bit values stored as hashes. It does not stop real-time phishing (a fake page relaying the code).
 */
@Service
public class MfaService {
    static final int STEP_SECONDS = 30;
    static final int DIGITS = 6;
    static final int DRIFT_STEPS = 1;
    static final int RECOVERY_CODES = 8;
    static final String ISSUER = "Intelligent Allocator";
    private static final String B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private final UserRepository users;
    private final MfaRecoveryCodeRepository recovery;
    private final PasswordEncoder encoder;
    private final AuthThrottle throttle;
    private final TokenService tokens;
    private final AuditService audit;
    private final byte[] aesKey;
    private final Vault vault;
    private final SecureRandom random = new SecureRandom();

    public MfaService(UserRepository users, MfaRecoveryCodeRepository recovery, PasswordEncoder encoder, AuthThrottle throttle, TokenService tokens,
                      AuditService audit, JwtService jwt, Vault vault) {
        this.vault = vault;
        this.users = users;
        this.recovery = recovery;
        this.encoder = encoder;
        this.throttle = throttle;
        this.tokens = tokens;
        this.audit = audit;
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update("intelligent-allocator/mfa-secret".getBytes(StandardCharsets.UTF_8));
            this.aesKey = sha.digest(jwt.secretBytes());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // ----------------------------------------------------------------------------------------------- crypto primitives
    String newSecret() {
        byte[] b = new byte[20];
        random.nextBytes(b);
        return base32(b);
    }

    /** New secrets are sealed with the data-encryption key (so they rotate with it); ones enrolled earlier used a key derived from the JWT secret. */
    String seal(String secret) { return vault.encryptText(secret, Vault.CTX_TOTP_SECRET); }

    /** The pre-data-key format. Kept (package-private) so tests can create data as an older version would have. */
    String legacySeal(String secret) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(secret.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    String unseal(String sealed) {
        if (Vault.isEncryptedText(sealed)) {
            try {
                return vault.decryptText(sealed, Vault.CTX_TOTP_SECRET);
            } catch (Vault.VaultException e) {
                return null;
            }
        }
        try {
            byte[] all = Base64.getUrlDecoder().decode(sealed);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return null;
        }
    }

    /** For the encryption migration: the value to store under the primary key, or null when it already is. Throws when the stored secret cannot be opened. */
    public String resealed(String stored) {
        if (stored == null) return null;
        if (Vault.isEncryptedText(stored)) return vault.resealText(stored, Vault.CTX_TOTP_SECRET);
        String secret = unseal(stored);
        if (secret == null) throw new Vault.VaultException("two-factor secret cannot be opened");
        return seal(secret);
    }

    static String codeAt(String secret, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(base32Decode(secret), "HmacSHA1"));
            byte[] h = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int offset = h[h.length - 1] & 0x0F;
            int binary = ((h[offset] & 0x7F) << 24) | ((h[offset + 1] & 0xFF) << 16) | ((h[offset + 2] & 0xFF) << 8) | (h[offset + 3] & 0xFF);
            return String.format("%0" + DIGITS + "d", binary % (int) Math.pow(10, DIGITS));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static long currentStep(long nowMillis) { return nowMillis / 1000 / STEP_SECONDS; }

    /** The step the code belongs to, if it is valid now and was not used before; otherwise null. Compares every candidate (no early exit). */
    static Long matchStep(String secret, String code, Long afterStep, long nowMillis) {
        String c = code.trim().replace(" ", "");
        if (c.length() != DIGITS || !c.chars().allMatch(Character::isDigit)) return null;
        long here = currentStep(nowMillis);
        Long found = null;
        for (long step = here - DRIFT_STEPS; step <= here + DRIFT_STEPS; step++) {
            boolean same = MessageDigest.isEqual(codeAt(secret, step).getBytes(StandardCharsets.UTF_8), c.getBytes(StandardCharsets.UTF_8));
            if (same && (afterStep == null || step > afterStep)) found = step;
        }
        return found;
    }

    static String otpauthUri(String email, String secret) {
        return "otpauth://totp/" + enc(ISSUER) + ":" + enc(email) + "?secret=" + secret + "&issuer=" + enc(ISSUER)
            + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + STEP_SECONDS;
    }

    private static String enc(String s) { return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }

    static String base32(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0, bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) { sb.append(B32.charAt((buffer >> (bits - 5)) & 31)); bits -= 5; }
        }
        if (bits > 0) sb.append(B32.charAt((buffer << (5 - bits)) & 31));
        return sb.toString();
    }

    static byte[] base32Decode(String s) {
        String in = s.toUpperCase().replace("=", "");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (char ch : in.toCharArray()) {
            int v = B32.indexOf(ch);
            if (v < 0) throw new IllegalArgumentException("bad base32");
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) { out.write((buffer >> (bits - 8)) & 0xFF); bits -= 8; }
        }
        return out.toByteArray();
    }

    private static String hashRecovery(String code) { return Hashes.sha256(code.trim().toLowerCase().replace("-", "")); }

    // ----------------------------------------------------------------------------------------------- used by sign-in
    public boolean enabled(User user) { return user.isTwoFactor(); }

    /** A 6-digit authenticator code or a recovery code. Consumes what it accepts (inside the caller's transaction). */
    public boolean verifyLoginCode(User user, String code) {
        String secret = user.getTotpSecretEnc() == null ? null : unseal(user.getTotpSecretEnc());
        if (secret != null) {
            Long step = matchStep(secret, code, user.getTotpLastStep(), System.currentTimeMillis());
            if (step != null) { user.setTotpLastStep(step); return true; }
        }
        var row = recovery.findFirstByUserIdAndCodeHashAndUsedAtIsNull(user.getId(), hashRecovery(code));
        if (row.isPresent()) { row.get().setUsedAt(LocalDateTime.now(ZoneOffset.UTC)); return true; }
        return false;
    }

    private List<String> issueRecoveryCodes(User user) {
        recovery.deleteAllOf(user.getId());
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            StringBuilder sb = new StringBuilder();
            for (int part = 0; part < 4; part++) {
                if (part > 0) sb.append('-');
                byte[] b = new byte[2];
                random.nextBytes(b);
                sb.append(String.format("%02x%02x", b[0], b[1]));
            }
            codes.add(sb.toString());
            MfaRecoveryCode row = new MfaRecoveryCode();
            row.setUserId(user.getId());
            row.setCodeHash(hashRecovery(sb.toString()));
            recovery.save(row);
        }
        return codes;
    }

    // ----------------------------------------------------------------------------------------------- endpoints
    private User load(AuthUser me) { return users.findById(me.id()).orElseThrow(() -> ApiException.unauthorized("Not authenticated")); }

    private String throttleKey(User user) {
        String key = AuthThrottle.key("login", user.getEmail());       // shares the sign-in failure budget: a stolen session cannot guess codes freely
        if (throttle.attempts(key, AuthThrottle.WINDOW) >= AuthThrottle.MAX_FAILURES) throw ApiException.tooMany("Too many failed attempts. Please wait a few minutes.");
        return key;
    }

    @Transactional(readOnly = true)
    public MfaStatus state(AuthUser me) {
        User user = load(me);
        return new MfaStatus(enabled(user), enabled(user) ? (int) recovery.countByUserIdAndUsedAtIsNull(user.getId()) : 0);
    }

    @Transactional
    public MfaSetupOut setup(AuthUser me) {
        User user = load(me);
        if (enabled(user)) throw ApiException.conflict("Two-factor authentication is already on. Turn it off first to set it up again.");
        String secret = newSecret();
        user.setTotpSecretEnc(seal(secret));
        user.setTotpLastStep(null);
        audit.ok("mfa.setup_started", me);
        return new MfaSetupOut(secret, otpauthUri(user.getEmail(), secret));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public MfaEnabledOut enable(AuthUser me, String code) {
        User user = load(me);
        if (enabled(user)) throw ApiException.conflict("Two-factor authentication is already on.");
        if (user.getTotpSecretEnc() == null) throw ApiException.conflict("Start the set-up first.");
        String key = throttleKey(user);
        String secret = unseal(user.getTotpSecretEnc());
        Long step = secret == null ? null : matchStep(secret, code, null, System.currentTimeMillis());
        if (step == null) {
            throttle.record(key);
            audit.action("mfa.enable").actor(me).outcome("failed").write();
            throw ApiException.badRequest("That code is not correct. Check the time on your phone and try the next code.");
        }
        user.setTotpEnabledAt(LocalDateTime.now(ZoneOffset.UTC));
        user.setTotpLastStep(step);
        List<String> codes = issueRecoveryCodes(user);
        tokens.endAllSessions(user);        // sessions that never passed the second step must not outlive its activation
        audit.ok("mfa.enabled", me);
        return new MfaEnabledOut(codes, tokens.issue(user));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public MfaEnabledOut newRecoveryCodes(AuthUser me, String code) {
        User user = load(me);
        if (!enabled(user)) throw ApiException.conflict("Two-factor authentication is not on.");
        String key = throttleKey(user);
        if (!verifyLoginCode(user, code)) { throttle.record(key); throw ApiException.badRequest("That code is not correct."); }
        List<String> codes = issueRecoveryCodes(user);
        audit.ok("mfa.recovery_codes_renewed", me);
        return new MfaEnabledOut(codes, null);
    }

    /** Needs both the password and a current code, so a stolen session alone cannot remove the second step. */
    @Transactional(noRollbackFor = ApiException.class)
    public MessageOut disable(AuthUser me, String password, String code) {
        User user = load(me);
        if (!enabled(user)) throw ApiException.conflict("Two-factor authentication is not on.");
        String key = throttleKey(user);
        if (!encoder.matches(password, user.getPasswordHash()) || !verifyLoginCode(user, code)) {
            throttle.record(key);
            audit.action("mfa.disable").actor(me).outcome("failed").write();
            throw ApiException.forbidden("The password or the code is not correct.");
        }
        user.setTotpSecretEnc(null);
        user.setTotpEnabledAt(null);
        user.setTotpLastStep(null);
        recovery.deleteAllOf(user.getId());
        audit.ok("mfa.disabled", me);
        return new MessageOut("Two-factor authentication is off.");
    }
}
