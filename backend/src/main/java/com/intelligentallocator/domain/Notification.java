package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A message for one person inside the app, written in the same transaction as the event it announces. */
@Entity
@Table(name = "notifications")
@Getter @Setter @NoArgsConstructor
public class Notification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(nullable = false, length = 40)
    private String kind;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(length = 500)
    private String body;
    @Column(length = 200)
    private String link;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "read_at")
    private LocalDateTime readAt;

    @PrePersist void onCreate() { createdAt = LocalDateTime.now(ZoneOffset.UTC); }
}
