package com.intelligentallocator.service;

import com.intelligentallocator.domain.Document;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.EmployeeDtos.EmployeeDetailOut;
import com.intelligentallocator.dto.EmployeeDtos.EmployeePageOut;
import com.intelligentallocator.dto.EmployeeDtos.EmployeeSummaryOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.DocumentRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.util.LevelParser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The employer's view of the workforce: who is visible, who is free, and what they can do.
 *
 * Visibility rule (one place): an active EMPLOYEE account whose profile is "open to work". Anyone else (a deactivated person, an employer's id,
 * an administrator's id) must look exactly like an id that does not exist.
 */
@Service
public class DirectoryService {
    static final char LIKE_ESCAPE = '!';

    @PersistenceContext
    private EntityManager em;

    private final EmployeeDataService data;
    private final UserRepository users;
    private final AllocationRepository allocations;
    private final DocumentRepository documents;
    private final DocumentService documentService;
    private final AuditService audit;
    private final Clock clock;

    public DirectoryService(EmployeeDataService data, UserRepository users, AllocationRepository allocations, DocumentRepository documents, DocumentService documentService,
                            AuditService audit, Clock clock) {
        this.data = data;
        this.users = users;
        this.allocations = allocations;
        this.documents = documents;
        this.documentService = documentService;
        this.audit = audit;
        this.clock = clock;
    }

    /** Typed `%` and `_` are literal characters, not wildcards (a pattern like %%%%% would make the database scan every row). */
    static String escapeLike(String s) {
        return s.replace(String.valueOf(LIKE_ESCAPE), "" + LIKE_ESCAPE + LIKE_ESCAPE).replace("%", "" + LIKE_ESCAPE + "%").replace("_", "" + LIKE_ESCAPE + "_");
    }

    public record Filter(String q, List<Long> skills, String minLevel, Integer minAvailableHours, String sort, int page, int size) {}

    @Transactional(readOnly = true)
    public EmployeePageOut list(Filter f) {
        if (f.skills() != null && f.skills().size() > 10) throw ApiException.unprocessable("skill: at most 10 skills");
        StringBuilder jpql = new StringBuilder("select p.userId from EmployeeProfile p, User u where u.id = p.userId and u.role = :role and u.active = true and p.openToWork = true");
        Map<String, Object> params = new HashMap<>();
        params.put("role", Role.EMPLOYEE);
        if (f.q() != null && !f.q().isBlank()) {
            // The bio is stored encrypted, so it is not searched.
            jpql.append(" and (u.fullName like :like escape '").append(LIKE_ESCAPE).append("' or p.headline like :like escape '").append(LIKE_ESCAPE)
                .append("' or p.location like :like escape '").append(LIKE_ESCAPE).append("' or exists (select 1 from EmployeeSkill es where es.employeeId = p.userId and es.label like :like escape '")
                .append(LIKE_ESCAPE).append("'))");
            params.put("like", "%" + escapeLike(f.q().trim()) + "%");
        }
        int requiredLevel = 1;
        if (f.minLevel() != null && !f.minLevel().isBlank()) {
            try {
                requiredLevel = LevelParser.parse(f.minLevel()).level();
            } catch (IllegalArgumentException e) {
                throw ApiException.unprocessable("min_level: " + e.getMessage());
            }
        }
        if (f.skills() != null) {
            for (int i = 0; i < f.skills().size(); i++) {
                jpql.append(" and exists (select 1 from EmployeeSkill s").append(i).append(" where s").append(i).append(".employeeId = p.userId and s").append(i)
                    .append(".skillId = :skill").append(i).append(" and s").append(i).append(".level >= :level)");
                params.put("skill" + i, f.skills().get(i));
            }
            if (!f.skills().isEmpty()) params.put("level", requiredLevel);
        }
        Query query = em.createQuery(jpql.toString());
        params.forEach(query::setParameter);
        @SuppressWarnings("unchecked") List<Long> found = query.getResultList();
        List<Long> ids = new ArrayList<>(found);

        LocalDate today = LocalDate.now(clock);
        Map<Long, Double> committed = ids.isEmpty() ? Map.of() : data.committedHours(ids, today, today);
        Map<Long, EmployeeProfile> profiles = new HashMap<>();
        Map<Long, String> names = new HashMap<>();
        if (!ids.isEmpty()) {
            em.createQuery("select p from EmployeeProfile p where p.userId in :ids", EmployeeProfile.class).setParameter("ids", ids).getResultList().forEach(p -> profiles.put(p.getUserId(), p));
            users.findAllById(ids).forEach(u -> names.put(u.getId(), u.getFullName()));
        }
        java.util.function.ToDoubleFunction<Long> free = id -> Math.max(0.0, profiles.get(id).getWeeklyCapacityHours() - committed.getOrDefault(id, 0.0));
        if (f.minAvailableHours() != null && f.minAvailableHours() > 0) ids.removeIf(id -> free.applyAsDouble(id) < f.minAvailableHours());
        Comparator<Long> byName = Comparator.comparing(id -> names.get(id).toLowerCase(Locale.ROOT));
        switch (f.sort() == null ? "name" : f.sort()) {
            case "available" -> ids.sort(Comparator.<Long>comparingDouble(id -> -free.applyAsDouble(id)).thenComparing(byName));
            case "experience" -> ids.sort(Comparator.<Long>comparingDouble(id -> -(profiles.get(id).getYearsExperience() == null ? 0.0 : profiles.get(id).getYearsExperience())).thenComparing(byName));
            default -> ids.sort(byName);
        }
        int total = ids.size();
        int from = Math.min(total, (f.page() - 1) * f.size());
        List<Long> pageIds = ids.subList(from, Math.min(total, from + f.size()));
        Map<Long, EmployeeData> loaded = data.load(pageIds, today, today, false, false);
        List<EmployeeSummaryOut> items = new ArrayList<>();
        for (Long id : pageIds) {
            EmployeeData d = loaded.get(id);
            if (d == null) continue;
            items.add(new EmployeeSummaryOut(id, d.user().getFullName(), d.profile().getHeadline(), d.profile().getLocation(), d.profile().getYearsExperience(),
                d.profile().getInterests() == null ? List.of() : d.profile().getInterests(), EmployeeDataService.topSkills(d, 8), d.skills().size(),
                EmployeeDataService.availabilityOf(d.profile(), d.committedHours())));
        }
        return new EmployeePageOut(items, total, f.page(), f.size());
    }

    private EmployeeData visibleEmployee(long employeeId) {
        LocalDate today = LocalDate.now(clock);
        EmployeeData d = data.load(List.of(employeeId), today, today, false, true).get(employeeId);
        if (d == null || !d.profile().isOpenToWork() || !d.user().isActive() || d.user().getRole() != Role.EMPLOYEE) throw ApiException.notFound("Employee not found");
        return d;
    }

    @Transactional(readOnly = true)
    public EmployeeDetailOut detail(AuthUser employer, long employeeId) {
        EmployeeData d = visibleEmployee(employeeId);
        // An employee's email is only shared with an employer they have agreed to work for.
        boolean agreed = allocations.countAgreedBetween(employeeId, employer.id()) > 0;
        audit.action("employee.profile_viewed").actor(employer).target("user", employeeId).write();
        return new EmployeeDetailOut(employeeId, d.user().getFullName(), agreed ? d.user().getEmail() : null, d.profile().getHeadline(), d.profile().getBio(),
            d.profile().getLocation(), d.profile().getYearsExperience(), d.profile().getInterests() == null ? List.of() : d.profile().getInterests(),
            EmployeeDataService.availabilityOf(d.profile(), d.committedHours()),
            d.skills().stream().map(s -> EmployeeDataService.skillOut(s, d.evidenceOf(s), null)).toList(),
            d.documents().stream().filter(Document::isSharedWithEmployers).map(DocumentService::documentOut).toList());
    }

    @Transactional(readOnly = true)
    public DocumentService.FileDownload download(AuthUser employer, long employeeId, long documentId) {
        visibleEmployee(employeeId);
        Document doc = documents.findById(documentId).orElse(null);
        if (doc == null || !doc.getEmployeeId().equals(employeeId) || !doc.isSharedWithEmployers()) throw ApiException.notFound("Document not found");
        audit.action("document.downloaded_by_employer").actor(employer).target("document", documentId).detail("employee_id", employeeId).write();
        return documentService.fileOf(doc);
    }
}
