package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "employee_skills", uniqueConstraints = @UniqueConstraint(name = "uq_employee_skill_label", columnNames = {"employee_id", "label_key"}))
@Getter @Setter @NoArgsConstructor
public class EmployeeSkill {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "employee_id", nullable = false)
    private Long employeeId;
    @Column(name = "skill_id")
    private Long skillId;
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "skill_id", insertable = false, updatable = false)
    private Skill skill;
    @Column(nullable = false)
    private String label;
    @Column(name = "label_key", nullable = false)
    private String labelKey;
    /** 1 (novice) .. 5 (expert) */
    @Column(nullable = false)
    private int level;
    @Column(name = "level_input", length = 80)
    private String levelInput;
    private Double years;
    @Column(length = 500)
    private String notes;
    /** True while the level is the neutral default (Intermediate) rather than something the employee stated. */
    @Column(name = "level_assumed", nullable = false)
    private boolean levelAssumed;
    @Column(name = "from_document", nullable = false)
    private boolean fromDocument;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(ZoneOffset.UTC); }
}
