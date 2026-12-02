package com.intelligentallocator.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "catalog_meta")
@Getter @Setter @NoArgsConstructor
public class CatalogMeta {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 60)
    private String dataset;
    @Column(nullable = false, length = 60)
    private String version;
    @Column(name = "source_file", nullable = false)
    private String sourceFile;
    @Column(nullable = false, length = 64)
    private String sha256;
    @Column(nullable = false, length = 120)
    private String license;
    @Column(name = "record_count", nullable = false)
    private int recordCount;
    @Column(name = "imported_at", nullable = false)
    private LocalDateTime importedAt;
}
