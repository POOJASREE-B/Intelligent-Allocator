package com.intelligentallocator.dto;

import com.intelligentallocator.exception.ApiException;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Weekly goals (set by the employer), the planner's explained proposals, and the daily tasks proposed for a goal. */
public final class WeekDtos {
    private WeekDtos() {}

    public record GoalIn(@NotNull LocalDate weekStart, @NotBlank @Size(min = 2, max = 200) String title, @Size(max = 2000) String description, Long requirementId,
                         @NotNull @DecimalMin("0.25") @DecimalMax("168") Double targetHours, @Pattern(regexp = "EMPLOYER|PLANNER", message = "must be EMPLOYER or PLANNER") String source,
                         @Size(max = 4000) String rationale) {
        public void validate() { PlanDtos.requireQuarter(targetHours); }
        public String desc() { return description == null ? "" : description.trim(); }
        public String origin() { return source == null ? "EMPLOYER" : source; }
    }

    public record GoalPatch(@Size(min = 2, max = 200) String title, @Size(max = 2000) String description, @DecimalMin("0.25") @DecimalMax("168") Double targetHours) {
        public void validate() {
            if (title == null && description == null && targetHours == null) throw ApiException.unprocessable("Nothing to change");
            if (targetHours != null) PlanDtos.requireQuarter(targetHours);
        }
    }

    public record GoalOut(long id, LocalDate weekStart, int position, String title, String description, Long requirementId, String requirement, double targetHours, String source,
                          String rationale, int taskCount, int tasksDone, double plannedHours, double doneHours, String status) {}

    public record WeekOut(LocalDate weekStart, LocalDate weekEnd, double capacityHours, double assignedHours, double plannedHours, double doneHours, boolean current, List<GoalOut> goals) {}

    public record WeeksOut(long allocationId, String side, boolean canSet, int hoursPerWeek, List<WeekOut> weeks) {}

    public record ProposedGoal(long requirementId, String requirement, String importance, String title, String description, double targetHours, int rank, double share, String rationale) {}

    public record ProposalOut(LocalDate weekStart, double capacityHours, List<ProposedGoal> goals, List<String> leftForLater, String flow, Map<String, Object> learned) {}

    public record ProposedTask(long weeklyGoalId, String goalTitle, String title, String description, LocalDate plannedDate, double estimatedHours, String rationale) {}

    public record TaskProposalOut(LocalDate weekStart, List<ProposedTask> tasks, double unplacedHours, List<String> notes) {}
}
