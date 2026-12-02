package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One trained ranking model (numbers only: weights, means, scales and the validation report - no personal data). */
@Entity
@Table(name = "ranker_models")
@Getter @Setter @NoArgsConstructor
public class RankerModelRow {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 40)
    private String source;
    @Column(nullable = false)
    private boolean active = true;
    @Column(nullable = false)
    private boolean selected;
    @Column(name = "n_outcomes", nullable = false)
    private int outcomes;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "json")
    private Map<String, Object> payload;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(ZoneOffset.UTC); }
}
