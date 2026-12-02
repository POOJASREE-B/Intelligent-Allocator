package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "documents")
@Getter @Setter @NoArgsConstructor
public class Document {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "employee_id", nullable = false)
    private Long employeeId;
    @Column(name = "employee_skill_id")
    private Long employeeSkillId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private DocumentKind kind;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(name = "original_filename", nullable = false)
    private String originalFilename;
    @Column(name = "content_type", nullable = false, length = 120)
    private String contentType;
    @Column(name = "size_bytes", nullable = false)
    private int sizeBytes;
    @Column(nullable = false, length = 64)
    private String sha256;
    @Column(name = "storage_name", nullable = false, length = 80)
    private String storageName;
    @Convert(converter = com.intelligentallocator.security.DocumentTextConverter.class) @Column(name = "extracted_text", columnDefinition = "mediumtext")
    private String extractedText;
    @Enumerated(EnumType.STRING) @Column(name = "extraction_status", nullable = false, length = 20)
    private ExtractionStatus extractionStatus;
    @Column(name = "shared_with_employers", nullable = false)
    private boolean sharedWithEmployers = true;
    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;

    @PrePersist void onCreate() { if (uploadedAt == null) uploadedAt = LocalDateTime.now(ZoneOffset.UTC); }
}
