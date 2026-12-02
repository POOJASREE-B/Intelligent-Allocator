package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

@Entity
@Table(name = "problems")
@Getter @Setter @NoArgsConstructor
public class Problem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "employer_id", nullable = false)
    private Long employerId;
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "employer_id", insertable = false, updatable = false)
    private User employer;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(nullable = false, columnDefinition = "text")
    private String description;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private ProblemStatus status = ProblemStatus.OPEN;
    @Column(name = "team_size", nullable = false)
    private int teamSize = 1;
    /** Per person. */
    @Column(name = "hours_per_week", nullable = false)
    private int hoursPerWeek = 20;
    @Column(name = "start_date")
    private LocalDate startDate;
    @Column(name = "end_date")
    private LocalDate endDate;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @OneToMany(mappedBy = "problem", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @Fetch(FetchMode.SUBSELECT) @OrderBy("id ASC")
    private List<ProblemRequirement> requirements = new ArrayList<>();

    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(ZoneOffset.UTC); }

    public void replaceRequirements(List<ProblemRequirement> items) {
        requirements.clear();
        for (ProblemRequirement r : items) { r.setProblem(this); requirements.add(r); }
    }
}
