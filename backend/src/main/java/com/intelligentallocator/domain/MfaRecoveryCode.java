package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "mfa_recovery_codes")
@Getter @Setter @NoArgsConstructor
public class MfaRecoveryCode {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;
    @Column(name = "used_at")
    private LocalDateTime usedAt;
}
