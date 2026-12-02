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

/** Who did what, when, from where. Append-only from the application's point of view. */
@Entity
@Table(name = "audit_logs")
@Getter @Setter @NoArgsConstructor
public class AuditLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "actor_id")
    private Long actorId;
    @Column(name = "actor_email", length = 254)
    private String actorEmail;
    @Column(name = "actor_role", length = 20)
    private String actorRole;
    @Column(nullable = false, length = 60)
    private String action;
    @Column(nullable = false, length = 12)
    private String outcome = "ok";
    @Column(name = "target_type", length = 30)
    private String targetType;
    @Column(name = "target_id")
    private Long targetId;
    @Column(length = 64)
    private String ip;
    @Column(name = "request_id", length = 64)
    private String requestId;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "json")
    private Map<String, Object> detail;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(ZoneOffset.UTC); }
}
