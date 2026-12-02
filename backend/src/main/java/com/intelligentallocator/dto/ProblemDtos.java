package com.intelligentallocator.dto;

import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.Importance;
import com.intelligentallocator.domain.ProblemStatus;
import com.intelligentallocator.dto.CatalogDtos.ExtractedSkillOut;
import com.intelligentallocator.dto.EmployeeDtos.AvailabilityOut;
import com.intelligentallocator.dto.EmployeeDtos.TopSkillOut;
import com.intelligentallocator.exception.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ProblemDtos {
    private ProblemDtos() {}

    public record RequirementIn(Long skillId, @Size(max = 255) String label, @Pattern(regexp = "MUST|NICE", message = "must be MUST or NICE") String importance, Object minLevel) {
        public void validate() {
            if (skillId == null && (label == null || label.isBlank())) throw ApiException.unprocessable("Each requirement needs a catalogue skill or a name");
        }
    }

    /** teamSize 1..200, hoursPerWeek 1..80; null means "use the default" (1 person, 20 h). */
    public record ProblemIn(@NotBlank @Size(min = 3, max = 200) String title, @NotBlank @Size(min = 10, max = 20_000) String description,
                            @Min(1) @Max(200) Integer teamSize, @Min(1) @Max(80) Integer hoursPerWeek, LocalDate startDate, LocalDate endDate,
                            @Valid @Size(max = 60) List<RequirementIn> requirements) {
        public void validate() {
            if (startDate != null && endDate != null && endDate.isBefore(startDate)) throw ApiException.unprocessable("End date must not be before the start date");
            // absurd dates (year 1 or 9999) only ever come from mistakes or attacks, and they would make every plan and weekly calculation walk millions of days
            if (startDate != null && (startDate.getYear() < 2000 || startDate.getYear() > 2100)) throw ApiException.unprocessable("Start date must be between the years 2000 and 2100");
            if (endDate != null && (endDate.getYear() < 2000 || endDate.getYear() > 2100)) throw ApiException.unprocessable("End date must be between the years 2000 and 2100");
            if (startDate != null && endDate != null && java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) > 5 * 366) throw ApiException.unprocessable("A project can run for at most five years");
            if (requirements != null) requirements.forEach(RequirementIn::validate);
        }
        public int team() { return teamSize == null ? 1 : teamSize; }
        public int hours() { return hoursPerWeek == null ? 20 : hoursPerWeek; }
        public List<RequirementIn> reqs() { return requirements == null ? new ArrayList<>() : requirements; }
    }

    public record PreviewIn(@NotBlank @Size(min = 3, max = 200) String title, @NotBlank @Size(min = 10, max = 20_000) String description,
                            @Min(1) @Max(200) Integer teamSize, @Min(1) @Max(80) Integer hoursPerWeek, LocalDate startDate, LocalDate endDate,
                            @Valid @Size(max = 60) List<RequirementIn> requirements, @Min(1) @Max(100) Integer limit, Boolean includeUnavailable) {
        public ProblemIn asProblem() { return new ProblemIn(title, description, teamSize, hoursPerWeek, startDate, endDate, requirements); }
        public int max() { return limit == null ? 20 : limit; }
        public boolean unavailableToo() { return Boolean.TRUE.equals(includeUnavailable); }
    }

    public record RequirementOut(long id, Long skillId, String label, String kind, Importance importance, int minLevel) {}

    public record ProblemOut(long id, String title, String description, ProblemStatus status, int teamSize, int hoursPerWeek, LocalDate startDate,
                             LocalDate endDate, LocalDateTime createdAt, String company, List<RequirementOut> requirements, long proposed, long accepted) {}

    public record RequirementResultOut(String label, String importance, int requiredLevel, String status, double credit, String via, Integer level,
                                       boolean corroborated, Double relatedness) {}

    public record ReasonOut(String feature, String label, double value, Double typical, double contribution) {}

    public record MatchOut(long employeeId, String fullName, String headline, String location, Double yearsExperience, double score, Double skillScore,
                           double textScore, List<RequirementResultOut> requirements, List<String> missingMust, List<TopSkillOut> topSkills,
                           AvailabilityOut availability, boolean fitsHours, boolean startsLate, AllocationStatus existingAllocationStatus,
                           Map<String, Double> features, List<ReasonOut> reasons) {}

    /** kind is "weighted" (Flask recommender), "formula" (built-in fallback) - the frontend shows anything but "learned" as a fixed formula. */
    public record RankingModelOut(String kind, String source, int outcomesUsed, String detail, Map<String, Double> weights, Map<String, Double> nestedCvNdcg10) {}

    public record MatchesOut(RankingModelOut rankingModel, Long problemId, int totalCandidates, int eligibleCandidates, List<RequirementOut> requirementsUsed,
                             List<ExtractedSkillOut> suggestedFromText, List<MatchOut> results) {}

    public record AllocationCreate(Long employeeId, @Min(1) @Max(80) Integer hoursPerWeek, LocalDate startDate, LocalDate endDate) {
        public void validate() { if (employeeId == null) throw ApiException.unprocessable("employee_id: is required"); }
    }

    public record RespondIn(Boolean accept) {
        public void validate() { if (accept == null) throw ApiException.unprocessable("accept: is required"); }
    }

    public record AllocationOut(long id, long problemId, String problemTitle, String problemDescription, String company, long employeeId, String employeeName,
                                int hoursPerWeek, LocalDate startDate, LocalDate endDate, AllocationStatus status, Double matchScore,
                                Map<String, Object> explanation, LocalDateTime createdAt, LocalDateTime respondedAt) {}
    public record EmployerSummaryOut(long openProblems, long employeesVisible, long employeesAvailableNow, long pendingRequests, long activeAllocations, long completedAllocations) {}
}
