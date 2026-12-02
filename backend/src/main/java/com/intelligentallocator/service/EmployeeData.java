package com.intelligentallocator.service;

import com.intelligentallocator.domain.Document;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.EmployeeSkill;
import com.intelligentallocator.domain.User;
import java.util.List;
import java.util.Map;

/** One employee with everything the ranking and the profile pages need, loaded in bulk (no per-person queries). */
public record EmployeeData(User user, EmployeeProfile profile, List<EmployeeSkill> skills, Map<Long, String> evidence, double committedHours,
                           String sharedText, List<Document> documents) {
    public String evidenceOf(EmployeeSkill s) { return evidence.getOrDefault(s.getId(), "DECLARED"); }
}
