package com.intelligentallocator.service;

import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.AuditLog;
import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.AdminDtos.AdminUserOut;
import com.intelligentallocator.dto.AdminDtos.AdminUserPage;
import com.intelligentallocator.dto.AdminDtos.AuditOut;
import com.intelligentallocator.dto.AdminDtos.AuditPage;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.AuditLogRepository;
import com.intelligentallocator.repository.MfaRecoveryCodeRepository;
import com.intelligentallocator.repository.ProblemRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Administration. Admins manage accounts and read the audit trail; they cannot see CVs, documents or rankings. */
@Service
public class AdminService {
    private static final char ESC = '\\';

    private final UserRepository users;
    private final ProblemRepository problems;
    private final AllocationRepository allocations;
    private final AuditLogRepository auditLogs;
    private final MfaRecoveryCodeRepository recoveryCodes;
    private final TokenService tokens;
    private final AuditService audit;

    public AdminService(UserRepository users, ProblemRepository problems, AllocationRepository allocations, AuditLogRepository auditLogs, MfaRecoveryCodeRepository recoveryCodes,
                        TokenService tokens, AuditService audit) {
        this.users = users;
        this.problems = problems;
        this.allocations = allocations;
        this.auditLogs = auditLogs;
        this.recoveryCodes = recoveryCodes;
        this.tokens = tokens;
        this.audit = audit;
    }

    private static String likeEscape(String s) { return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"); }
    private static LocalDateTime now() { return LocalDateTime.now(ZoneOffset.UTC); }

    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> byRole = new LinkedHashMap<>();
        for (Role r : Role.values()) byRole.put(r.name().toLowerCase(Locale.ROOT), users.countByRole(r));
        out.put("users", byRole);
        out.put("inactive_users", users.countByActiveFalse());
        out.put("new_users_7d", users.countByCreatedAtGreaterThanEqual(now().minusDays(7)));
        out.put("problems", problems.count());
        out.put("allocations", allocations.count());
        out.put("accepted_allocations", allocations.countByStatus(AllocationStatus.ACCEPTED));
        LocalDateTime day = now().minusDays(1);
        out.put("failed_logins_24h", auditLogs.countByActionAndOutcomeNotAndCreatedAtGreaterThanEqual("auth.login", "ok", day));
        out.put("denied_actions_24h", auditLogs.countByOutcomeAndCreatedAtGreaterThanEqual("denied", day));
        return out;
    }

    @Transactional(readOnly = true)
    public AdminUserPage users(String q, Role role, Boolean active, int page, int size) {
        Specification<User> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (q != null && !q.isBlank()) {
                String needle = "%" + likeEscape(q.trim().toLowerCase(Locale.ROOT)) + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("email")), needle, ESC), cb.like(cb.lower(root.get("fullName")), needle, ESC)));
            }
            if (role != null) p.add(cb.equal(root.get("role"), role));
            if (active != null) p.add(cb.equal(root.get("active"), active));
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<User> rows = users.findAll(spec, PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "id")));
        return new AdminUserPage(rows.getContent().stream().map(u -> new AdminUserOut(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.getCompany(), u.isActive(),
            u.getCreatedAt(), u.getLastLoginAt(), u.getTotpEnabledAt() != null)).toList(), rows.getTotalElements(), page, size);
    }

    private User target(long id) { return users.findById(id).orElseThrow(() -> ApiException.notFound("User not found")); }

    /** Locks the account out at once: its access tokens stop working immediately and its refresh tokens are gone. */
    @Transactional
    public MessageOut deactivate(AuthUser admin, long userId) {
        User t = target(userId);
        if (t.getId().equals(admin.id())) throw ApiException.conflict("You cannot deactivate your own account");
        if (t.getRole() == Role.ADMIN) throw ApiException.conflict("Administrators cannot be deactivated here");
        if (t.isActive()) {
            t.setActive(false);
            tokens.endAllSessions(t);
            users.saveAndFlush(t);
        }
        audit.action("admin.user_deactivated").actor(admin).target("user", t.getId()).write();
        return new MessageOut("Account deactivated");
    }

    @Transactional
    public MessageOut reactivate(AuthUser admin, long userId) {
        User t = target(userId);
        if (!t.isActive()) {
            t.setActive(true);
            users.saveAndFlush(t);
        }
        audit.action("admin.user_reactivated").actor(admin).target("user", t.getId()).write();
        return new MessageOut("Account reactivated");
    }

    /**
     * For someone who lost their phone and their recovery codes. Turns their second step off and signs them out everywhere; they sign in with
     * the password and can set it up again. Recorded in the audit trail with who did it.
     */
    @Transactional
    public MessageOut resetTwoFactor(AuthUser admin, long userId) {
        User t = target(userId);
        if (t.getId().equals(admin.id())) throw ApiException.conflict("Use Account & security to change your own two-factor settings");
        t.setTotpSecretEnc(null);
        t.setTotpEnabledAt(null);
        t.setTotpLastStep(null);
        recoveryCodes.deleteAllOf(t.getId());
        tokens.endAllSessions(t);
        users.saveAndFlush(t);
        audit.action("admin.two_factor_reset").actor(admin).target("user", t.getId()).write();
        return new MessageOut("Two-factor authentication was reset for this account");
    }

    @Transactional(readOnly = true)
    public AuditPage audit(String action, String outcome, String actor, int page, int size) {
        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (action != null && !action.isBlank()) p.add(cb.like(root.get("action"), likeEscape(action) + "%", ESC));
            if (outcome != null && !outcome.isBlank()) p.add(cb.equal(root.get("outcome"), outcome));
            if (actor != null && !actor.isBlank()) p.add(cb.like(cb.lower(root.get("actorEmail")), "%" + likeEscape(actor.trim().toLowerCase(Locale.ROOT)) + "%", ESC));
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<AuditLog> rows = auditLogs.findAll(spec, PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "id")));
        return new AuditPage(rows.getContent().stream().map(a -> new AuditOut(a.getId(), a.getCreatedAt(), a.getActorId(), a.getActorEmail(), a.getActorRole(), a.getAction(),
            a.getOutcome(), a.getTargetType(), a.getTargetId(), a.getIp(), a.getRequestId(), a.getDetail())).toList(), rows.getTotalElements(), page, size);
    }
}
