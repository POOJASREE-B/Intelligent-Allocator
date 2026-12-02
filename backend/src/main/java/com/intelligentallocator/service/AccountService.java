package com.intelligentallocator.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.AuditLog;
import com.intelligentallocator.domain.Document;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.EmployeeSkill;
import com.intelligentallocator.domain.Problem;
import com.intelligentallocator.domain.ProblemRequirement;
import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.AuthDtos.DeleteAccountIn;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.AuditLogRepository;
import com.intelligentallocator.repository.DocumentRepository;
import com.intelligentallocator.repository.EmployeeProfileRepository;
import com.intelligentallocator.repository.EmployeeSkillRepository;
import com.intelligentallocator.repository.ProblemRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Self-service: download everything held about you, and erase your account. */
@Service
public class AccountService {
    private final UserRepository users;
    private final EmployeeProfileRepository profiles;
    private final EmployeeSkillRepository skills;
    private final DocumentRepository documents;
    private final ProblemRepository problems;
    private final AllocationRepository allocations;
    private final AuditLogRepository auditLogs;
    private final DocumentService documentService;
    private final PasswordEncoder encoder;
    private final AuthThrottle throttle;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;

    public AccountService(UserRepository users, EmployeeProfileRepository profiles, EmployeeSkillRepository skills, DocumentRepository documents, ProblemRepository problems,
                          AllocationRepository allocations, AuditLogRepository auditLogs, DocumentService documentService, PasswordEncoder encoder, AuthThrottle throttle,
                          AuditService audit, TransactionTemplate tx, ObjectMapper mapper) {
        this.users = users;
        this.profiles = profiles;
        this.skills = skills;
        this.documents = documents;
        this.problems = problems;
        this.allocations = allocations;
        this.auditLogs = auditLogs;
        this.documentService = documentService;
        this.encoder = encoder;
        this.throttle = throttle;
        this.audit = audit;
        this.tx = tx;
        this.mapper = mapper.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    private static Object plain(Object v) {
        if (v instanceof Enum<?> e) return e.name();
        if (v instanceof java.time.temporal.Temporal) return v.toString();
        return v;
    }

    private static Map<String, Object> row(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, plain(v)));
        return out;
    }

    /**
     * Everything the system holds about this account, as one JSON file (GDPR article 15 / 20 style). Never includes the password hash, tokens,
     * or other people's data. Uploaded files themselves are downloaded from the Documents page.
     */
    @Transactional(readOnly = true)
    public byte[] export(AuthUser me) {
        User user = users.findById(me.id()).orElseThrow();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("exported_at", LocalDateTime.now(ZoneOffset.UTC).toString());
        Map<String, Object> account = new LinkedHashMap<>();
        account.put("id", user.getId());
        account.put("email", user.getEmail());
        account.put("full_name", user.getFullName());
        account.put("role", user.getRole());
        account.put("company", user.getCompany());
        account.put("created_at", user.getCreatedAt());
        account.put("last_login_at", user.getLastLoginAt());
        account.put("password_changed_at", user.getPasswordChangedAt());
        data.put("account", row(account));
        List<Allocation> mine;
        if (user.getRole() == Role.EMPLOYEE) {
            EmployeeProfile p = profiles.findById(user.getId()).orElse(null);
            if (p != null) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("headline", p.getHeadline());
                m.put("bio", p.getBio());
                m.put("location", p.getLocation());
                m.put("years_experience", p.getYearsExperience());
                m.put("interests", p.getInterests());
                m.put("weekly_capacity_hours", p.getWeeklyCapacityHours());
                m.put("available_from", p.getAvailableFrom());
                m.put("open_to_work", p.isOpenToWork());
                m.put("updated_at", p.getUpdatedAt());
                data.put("profile", row(m));
            } else {
                data.put("profile", null);
            }
            List<Object> skillRows = new ArrayList<>();
            for (EmployeeSkill s : skills.findByEmployeeId(user.getId())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("label", s.getLabel());
                m.put("level", s.getLevel());
                m.put("level_input", s.getLevelInput());
                m.put("years", s.getYears());
                m.put("notes", s.getNotes());
                m.put("level_assumed", s.isLevelAssumed());
                m.put("from_document", s.isFromDocument());
                m.put("created_at", s.getCreatedAt());
                skillRows.add(row(m));
            }
            data.put("skills", skillRows);
            List<Object> docRows = new ArrayList<>();
            for (Document d : documents.findByEmployeeIdOrderByUploadedAtDesc(user.getId())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", d.getId());
                m.put("kind", d.getKind());
                m.put("title", d.getTitle());
                m.put("original_filename", d.getOriginalFilename());
                m.put("content_type", d.getContentType());
                m.put("size_bytes", d.getSizeBytes());
                m.put("sha256", d.getSha256());
                m.put("extraction_status", d.getExtractionStatus());
                m.put("shared_with_employers", d.isSharedWithEmployers());
                m.put("uploaded_at", d.getUploadedAt());
                m.put("extracted_text", d.getExtractedText());
                docRows.add(row(m));
            }
            data.put("documents", docRows);
            mine = allocations.findByEmployeeIdOrderByCreatedAtDesc(user.getId());
        } else {
            List<Object> problemRows = new ArrayList<>();
            for (Problem p : problems.findByEmployerIdOrderByCreatedAtDesc(user.getId())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.getId());
                m.put("title", p.getTitle());
                m.put("description", p.getDescription());
                m.put("status", p.getStatus());
                m.put("team_size", p.getTeamSize());
                m.put("hours_per_week", p.getHoursPerWeek());
                m.put("start_date", p.getStartDate());
                m.put("end_date", p.getEndDate());
                m.put("created_at", p.getCreatedAt());
                Map<String, Object> out = row(m);
                List<Object> reqs = new ArrayList<>();
                for (ProblemRequirement r : p.getRequirements()) {
                    Map<String, Object> rm = new LinkedHashMap<>();
                    rm.put("label", r.getLabel());
                    rm.put("importance", r.getImportance());
                    rm.put("min_level", r.getMinLevel());
                    reqs.add(row(rm));
                }
                out.put("requirements", reqs);
                problemRows.add(out);
            }
            data.put("problems", problemRows);
            mine = allocations.findAllOfEmployer(user.getId());
        }
        List<Object> allocRows = new ArrayList<>();
        for (Allocation a : mine) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("problem_id", a.getProblemId());
            m.put("hours_per_week", a.getHoursPerWeek());
            m.put("start_date", a.getStartDate());
            m.put("end_date", a.getEndDate());
            m.put("status", a.getStatus());
            m.put("match_score", a.getMatchScore());
            m.put("created_at", a.getCreatedAt());
            m.put("responded_at", a.getRespondedAt());
            allocRows.add(row(m));
        }
        data.put("allocations", allocRows);
        List<Object> trail = new ArrayList<>();
        for (AuditLog a : auditLogs.findTop1000ByActorIdOrderByIdDesc(user.getId())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("created_at", a.getCreatedAt());
            m.put("action", a.getAction());
            m.put("outcome", a.getOutcome());
            m.put("ip", a.getIp());
            m.put("target_type", a.getTargetType());
            m.put("target_id", a.getTargetId());
            trail.add(row(m));
        }
        data.put("audit_trail", trail);
        audit.action("account.export").actor(me).write();
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(data).getBytes(StandardCharsets.UTF_8);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("could not write the export", e);
        }
    }

    /**
     * Permanent. Needs the password (a stolen session must not be able to erase an account). Refused while it would break someone else's
     * running commitment, so nobody's accepted assignment silently disappears.
     */
    public MessageOut delete(AuthUser me, DeleteAccountIn in) {
        String key = AuthThrottle.key("login", me.email());
        if (throttle.attempts(key, AuthThrottle.WINDOW) >= AuthThrottle.MAX_FAILURES) throw ApiException.tooMany("Too many failed attempts. Please wait a few minutes.");
        User user = tx.execute(s -> users.findById(me.id()).orElseThrow(() -> ApiException.notFound("User not found")));
        if (!encoder.matches(in.password(), user.getPasswordHash())) {
            throttle.record(key);
            audit.action("account.delete").actor(me).outcome("failed").detail("reason", "wrong password").write();
            throw ApiException.forbidden("The password is not correct");
        }
        tx.executeWithoutResult(s -> {
            if (me.role() == Role.ADMIN && users.countByRoleAndActiveTrueAndIdNot(Role.ADMIN, me.id()) == 0) {
                throw ApiException.conflict("You are the only active administrator. Create another one first.");
            }
            if (allocations.countAcceptedAsEmployee(me.id()) > 0 || allocations.countAcceptedAsEmployer(me.id()) > 0) {
                throw ApiException.conflict("You have accepted assignments in progress. Complete or cancel them first, so nobody is left without notice.");
            }
            // The audit trail keeps the fact that an erasure happened, but no longer says whose: the e-mail snapshot is blanked everywhere
            // (rows from failed sign-ins carry the typed address but no actor id, so they are matched by address as well).
            auditLogs.blankEmail(me.id(), user.getEmail().toLowerCase());
            users.deleteById(me.id());              // the database cascades: profile, skills, documents, problems, allocations, plans, tokens
            users.flush();
        });
        documentService.eraseFolderOf(me.id());
        audit.action("account.deleted").target("user", me.id()).detail("role", me.role().name()).write();
        return new MessageOut("Your account and everything attached to it has been deleted.");
    }
}
