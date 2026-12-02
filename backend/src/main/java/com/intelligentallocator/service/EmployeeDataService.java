package com.intelligentallocator.service;

import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.Document;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.EmployeeSkill;
import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.EmployeeDtos.AvailabilityOut;
import com.intelligentallocator.dto.EmployeeDtos.EmployeeSkillOut;
import com.intelligentallocator.dto.EmployeeDtos.TopSkillOut;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.DocumentRepository;
import com.intelligentallocator.repository.DocumentSkillMentionRepository;
import com.intelligentallocator.repository.EmployeeProfileRepository;
import com.intelligentallocator.repository.EmployeeSkillRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.util.LevelParser;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Loads employees in bulk (a fixed number of queries however many people) and turns them into API objects. */
@Service
public class EmployeeDataService {
    public static final LocalDate FAR_FUTURE = LocalDate.of(9999, 12, 31);
    static final int MAX_DOC_CHARS_FOR_MATCHING = 30_000;

    private final UserRepository users;
    private final EmployeeProfileRepository profiles;
    private final EmployeeSkillRepository skills;
    private final DocumentRepository documents;
    private final DocumentSkillMentionRepository mentions;
    private final AllocationRepository allocations;

    public EmployeeDataService(UserRepository users, EmployeeProfileRepository profiles, EmployeeSkillRepository skills, DocumentRepository documents,
                               DocumentSkillMentionRepository mentions, AllocationRepository allocations) {
        this.users = users;
        this.profiles = profiles;
        this.skills = skills;
        this.documents = documents;
        this.mentions = mentions;
        this.allocations = allocations;
    }

    /** Weekly hours already promised to problems in [start, end] (ACCEPTED allocations only: a request still waiting for an answer reserves nothing). */
    public Map<Long, Double> committedHours(Collection<Long> employeeIds, LocalDate start, LocalDate end, Long excludeAllocationId) {
        if (employeeIds.isEmpty()) return Map.of();
        LocalDate windowEnd = end == null ? FAR_FUTURE : end;
        List<Object[]> rows = excludeAllocationId == null
            ? allocations.committedHours(employeeIds, AllocationStatus.CAPACITY_HOLDING, start, windowEnd)
            : allocations.committedHoursExcluding(employeeIds, AllocationStatus.CAPACITY_HOLDING, start, windowEnd, excludeAllocationId);
        Map<Long, Double> out = new HashMap<>();
        for (Object[] r : rows) out.put((Long) r[0], ((Number) r[1]).doubleValue());
        return out;
    }

    public Map<Long, Double> committedHours(Collection<Long> employeeIds, LocalDate start, LocalDate end) { return committedHours(employeeIds, start, end, null); }

    public static AvailabilityOut availabilityOf(EmployeeProfile profile, double committed) {
        int capacity = profile.getWeeklyCapacityHours();
        int utilization = capacity <= 0 ? (committed > 0 ? 100 : 0) : (int) Math.round(committed * 100.0 / capacity);
        return new AvailabilityOut(capacity, committed, Math.max(0.0, capacity - committed), profile.getAvailableFrom(), utilization);
    }

    public Map<Long, EmployeeData> load(Collection<Long> userIds, LocalDate windowStart, LocalDate windowEnd, boolean withText, boolean withDocuments) {
        if (userIds.isEmpty()) return Map.of();
        Map<Long, User> userMap = new HashMap<>();
        for (User u : users.findAllById(userIds)) if (u.getRole() == Role.EMPLOYEE && u.isActive()) userMap.put(u.getId(), u);
        Map<Long, EmployeeProfile> profileMap = new HashMap<>();
        for (EmployeeProfile p : profiles.findAllById(userIds)) profileMap.put(p.getUserId(), p);
        Map<Long, List<EmployeeSkill>> skillMap = new HashMap<>();
        for (EmployeeSkill s : skills.findByEmployeeIdInOrderByLevelDescLabelAsc(userIds)) skillMap.computeIfAbsent(s.getEmployeeId(), k -> new ArrayList<>()).add(s);

        // evidence: explicit proof links, and catalogue skills that a document of the employee mentions
        Map<Long, Set<Long>> proof = new HashMap<>();
        for (Object[] r : documents.proofLinks(userIds)) proof.computeIfAbsent((Long) r[0], k -> new HashSet<>()).add((Long) r[1]);
        Map<Long, Set<Long>> mentioned = new HashMap<>();
        for (Object[] r : mentions.mentionedSkills(userIds)) mentioned.computeIfAbsent((Long) r[0], k -> new HashSet<>()).add((Long) r[1]);

        Map<Long, List<String>> texts = new HashMap<>();
        if (withText) {
            for (Object[] r : documents.sharedTexts(userIds)) {
                String text = (String) r[1];
                texts.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add(text.length() > MAX_DOC_CHARS_FOR_MATCHING ? text.substring(0, MAX_DOC_CHARS_FOR_MATCHING) : text);
            }
        }
        Map<Long, List<Document>> docMap = new HashMap<>();
        if (withDocuments) for (Document d : documents.findByEmployeeIdInOrderByUploadedAtDesc(userIds)) docMap.computeIfAbsent(d.getEmployeeId(), k -> new ArrayList<>()).add(d);

        Map<Long, Double> committed = committedHours(userIds, windowStart, windowEnd);
        Map<Long, EmployeeData> result = new LinkedHashMap<>();
        for (Long id : userIds) {
            User user = userMap.get(id);
            EmployeeProfile profile = profileMap.get(id);
            if (user == null || profile == null) continue;
            List<EmployeeSkill> own = skillMap.getOrDefault(id, List.of());
            Map<Long, String> evidence = new HashMap<>();
            for (EmployeeSkill s : own) {
                if (proof.getOrDefault(id, Set.of()).contains(s.getId())) evidence.put(s.getId(), "PROOF_ATTACHED");
                else if (s.getSkillId() != null && mentioned.getOrDefault(id, Set.of()).contains(s.getSkillId())) evidence.put(s.getId(), "MENTIONED_IN_DOCUMENT");
                else evidence.put(s.getId(), "DECLARED");
            }
            result.put(id, new EmployeeData(user, profile, own, evidence, committed.getOrDefault(id, 0.0), String.join("\n", texts.getOrDefault(id, List.of())),
                docMap.getOrDefault(id, List.of())));
        }
        return result;
    }

    public EmployeeData loadOne(Long userId, LocalDate start, LocalDate end, boolean withDocuments) {
        return load(List.of(userId), start, end, false, withDocuments).get(userId);
    }

    public static EmployeeSkillOut skillOut(EmployeeSkill s, String evidence, String interpretation) {
        var catalogue = s.getSkill();
        if (interpretation == null && s.isLevelAssumed()) interpretation = "No level stated yet, so Intermediate (3/5) is assumed - set your own level any time";
        else if (interpretation == null && s.getLevelInput() != null) {
            try {            // always show how the typed level was understood, not only right after saving it
                interpretation = LevelParser.parse(s.getLevelInput()).how();
            } catch (IllegalArgumentException ignored) { /* keep null */ }
        }
        return new EmployeeSkillOut(s.getId(), s.getSkillId(), s.getLabel(), catalogue == null ? null : catalogue.getKind().value(),
            catalogue == null ? null : catalogue.getCategory(), s.getLevel(), LevelParser.LEVEL_LABELS.get(s.getLevel()), s.getLevelInput(), s.getYears(),
            s.getNotes(), evidence, interpretation, s.isLevelAssumed(), s.isFromDocument());
    }

    public static List<TopSkillOut> topSkills(EmployeeData data, int limit) {
        List<TopSkillOut> out = new ArrayList<>();
        for (EmployeeSkill s : data.skills()) { if (out.size() >= limit) break; out.add(new TopSkillOut(s.getLabel(), s.getLevel())); }
        return out;
    }
}
