package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One failed sign-in (or one registration) from a client, kept in the database so throttling survives restarts and several instances. */
@Entity
@Table(name = "auth_attempts")
@Getter @Setter @NoArgsConstructor
public class AuthAttempt {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "attempt_key", nullable = false, length = 64)
    private String attemptKey;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(ZoneOffset.UTC); }
}
