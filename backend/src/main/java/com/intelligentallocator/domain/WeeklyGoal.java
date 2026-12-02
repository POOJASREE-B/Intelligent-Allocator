package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** What one week of an allocation must achieve. Set by the employer, by hand or from the planner's explained proposal. */
@Entity
@Table(name = "weekly_goals")
@Getter @Setter @NoArgsConstructor
public class WeeklyGoal {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "allocation_id", nullable = false)
    private Long allocationId;
    /** Always a Monday. */
    @Column(name = "week_start", nullable = false)
    private LocalDate weekStart;
    @Column(nullable = false)
    private int position;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(nullable = false, columnDefinition = "text")
    private String description = "";
    @Column(name = "requirement_id")
    private Long requirementId;
    @Column(name = "target_minutes", nullable = false)
    private int targetMinutes;
    /** EMPLOYER (written by hand) or PLANNER (taken from the explained proposal). */
    @Column(nullable = false, length = 10)
    private String source = "EMPLOYER";
    @Column(columnDefinition = "text")
    private String rationale;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist void onCreate() { createdAt = LocalDateTime.now(ZoneOffset.UTC); updatedAt = createdAt; }
    @PreUpdate void onUpdate() { updatedAt = LocalDateTime.now(ZoneOffset.UTC); }
}
