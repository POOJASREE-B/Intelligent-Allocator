package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "allocations")
@Getter @Setter @NoArgsConstructor
public class Allocation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "problem_id", nullable = false)
    private Long problemId;
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "problem_id", insertable = false, updatable = false)
    private Problem problem;
    @Column(name = "employee_id", nullable = false)
    private Long employeeId;
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "employee_id", insertable = false, updatable = false)
    private User employee;
    @Column(name = "hours_per_week", nullable = false)
    private int hoursPerWeek;
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;
    @Column(name = "end_date")
    private LocalDate endDate;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private AllocationStatus status = AllocationStatus.PROPOSED;
    @Column(name = "match_score")
    private Double matchScore;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "json")
    private Map<String, Object> explanation;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "responded_at")
    private LocalDateTime respondedAt;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(ZoneOffset.UTC); }
}
