package com.intelligentallocator.dto;

import com.intelligentallocator.domain.DocumentKind;
import com.intelligentallocator.domain.ExtractionStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class EmployeeDtos {
    private EmployeeDtos() {}

    /** weekly_capacity_hours, committed_hours, available_hours as before, plus utilization_percent (committed / capacity). */
    public record AvailabilityOut(int weeklyCapacityHours, double committedHours, double availableHours, LocalDate availableFrom, int utilizationPercent) {}
    public record TopSkillOut(String label, int level) {}

    public record EmployeeSkillIn(Long skillId, String label, Object level, Double years, String notes) {}

    public record EmployeeSkillOut(long id, Long skillId, String label, String kind, String category, int level, String levelLabel, String levelInput,
                                   Double years, String notes, String evidence, String levelInterpretation, boolean levelAssumed, boolean fromDocument) {}

    public record SuggestionOut(long skillId, String label, String kind, String mention, int occurrences, long documentId, String documentTitle,
                                boolean alreadyAdded) {}

    public record DocumentOut(long id, DocumentKind kind, String title, String originalFilename, String contentType, int sizeBytes,
                              LocalDateTime uploadedAt, ExtractionStatus extractionStatus, String extractionDetail, boolean sharedWithEmployers,
                              Long employeeSkillId, List<SuggestionOut> suggestions, List<String> autoAdded) {
        public DocumentOut withSuggestions(List<SuggestionOut> s, String detail, List<String> added) {
            return new DocumentOut(id, kind, title, originalFilename, contentType, sizeBytes, uploadedAt, extractionStatus,
                detail != null ? detail : extractionDetail, sharedWithEmployers, employeeSkillId, s, added == null ? new ArrayList<>() : added);
        }
    }

    public record ProfileOut(long userId, String email, String fullName, String headline, String bio, String location, Double yearsExperience,
                             List<String> interests, boolean openToWork, AvailabilityOut availability, int skillCount, int unsetLevelCount,
                             int documentCount) {}

    public record EmployeeSummaryOut(long id, String fullName, String headline, String location, Double yearsExperience, List<String> interests,
                                     List<TopSkillOut> topSkills, int skillCount, AvailabilityOut availability) {}
    public record EmployeePageOut(List<EmployeeSummaryOut> items, long total, int page, int size) {}

    public record EmployeeDetailOut(long id, String fullName, String email, String headline, String bio, String location, Double yearsExperience,
                                    List<String> interests, AvailabilityOut availability, List<EmployeeSkillOut> skills, List<DocumentOut> documents) {}
    public record MySummaryOut(ProfileOut profile, long pendingRequests, long activeAllocations) {}
}
