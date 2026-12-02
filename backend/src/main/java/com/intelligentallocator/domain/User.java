package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "users")
@Getter @Setter @NoArgsConstructor
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 254)
    private String email;
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private Role role;
    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;
    @Column(length = 160)
    private String company;
    @Column(name = "is_active", nullable = false)
    private boolean active = true;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    /** Access tokens carry this number; raising it signs the person out of every device at once. */
    @Column(name = "token_version", nullable = false)
    private int tokenVersion = 0;
    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;
    @Column(name = "password_changed_at")
    private LocalDateTime passwordChangedAt;
    @Column(name = "totp_secret_enc")
    private String totpSecretEnc;
    @Column(name = "totp_enabled_at")
    private LocalDateTime totpEnabledAt;
    @Column(name = "totp_last_step")
    private Long totpLastStep;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = LocalDateTime.now(ZoneOffset.UTC); }

    public boolean isTwoFactor() { return totpEnabledAt != null && totpSecretEnc != null; }
}
