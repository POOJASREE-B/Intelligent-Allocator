package com.intelligentallocator.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "problem_requirements")
@Getter @Setter @NoArgsConstructor
public class ProblemRequirement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "problem_id", nullable = false)
    private Problem problem;
    @Column(name = "skill_id")
    private Long skillId;
    @Column(nullable = false)
    private String label;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10)
    private Importance importance = Importance.MUST;
    @Column(name = "min_level", nullable = false)
    private int minLevel = 3;
}
