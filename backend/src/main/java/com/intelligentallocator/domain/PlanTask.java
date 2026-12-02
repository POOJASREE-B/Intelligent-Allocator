package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "plan_tasks")
@Getter @Setter @NoArgsConstructor
public class PlanTask {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "allocation_id", nullable = false)
    private Long allocationId;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(nullable = false, columnDefinition = "text")
    private String description = "";
    /** Empty = in the backlog, not scheduled yet. */
    @Column(name = "planned_date")
    private LocalDate plannedDate;
    @Column(name = "estimated_minutes", nullable = false)
    private int estimatedMinutes;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10)
    private TaskStatus status = TaskStatus.TODO;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    @Column(name = "actual_minutes")
    private Integer actualMinutes;
    @Column(name = "completion_note", columnDefinition = "text")
    private String completionNote;
    /** Who wrote the task: AUTO (drafted when the allocation was accepted), EMPLOYER or EMPLOYEE. */
    @Column(nullable = false, length = 10)
    private String origin = "EMPLOYEE";
    /** Work the employee logged that the plan did not contain: recorded as done, shown beside the plan, counted in the timesheet. */
    @Column(name = "is_extra", nullable = false)
    private boolean extra = false;
    /** The weekly goal this task serves, if any. */
    /** Blueprint phase (structure, features, build, quality, release, handover); null for a task somebody wrote by hand. */
    @Column(length = 20)
    private String phase;
    /** ESSENTIAL, MUST, SHOULD or COULD for a task drafted from the blueprint; null for a task somebody wrote by hand (treated as a must). */
    @Column(length = 10)
    private String priority;
    /** JSON array of reference links (see SourceJson). */
    @Column(columnDefinition = "text")
    private String sources;

    @Column(name = "weekly_goal_id")
    private Long weeklyGoalId;
    /** Why the planner suggested this task (empty for a task the employee wrote). */
    @Column(columnDefinition = "text")
    private String rationale;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist void onCreate() { createdAt = LocalDateTime.now(ZoneOffset.UTC); updatedAt = createdAt; }
    @PreUpdate void onUpdate() { updatedAt = LocalDateTime.now(ZoneOffset.UTC); }
}
