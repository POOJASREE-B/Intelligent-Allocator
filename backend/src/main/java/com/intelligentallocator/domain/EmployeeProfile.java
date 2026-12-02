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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "employee_profiles")
@Getter @Setter @NoArgsConstructor
public class EmployeeProfile {
    @Id @Column(name = "user_id")
    private Long userId;
    @Column(length = 200)
    private String headline;
    @Convert(converter = com.intelligentallocator.security.ProfileBioConverter.class) @Column(columnDefinition = "text")
    private String bio;
    @Column(length = 120)
    private String location;
    @Column(name = "years_experience")
    private Double yearsExperience;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "json")
    private List<String> interests = new ArrayList<>();
    @Column(name = "weekly_capacity_hours", nullable = false)
    private int weeklyCapacityHours = 40;
    @Column(name = "available_from")
    private LocalDate availableFrom;
    /** False hides the profile from employers. */
    @Column(name = "open_to_work", nullable = false)
    private boolean openToWork = true;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist @PreUpdate void touch() { updatedAt = LocalDateTime.now(ZoneOffset.UTC); }
}
