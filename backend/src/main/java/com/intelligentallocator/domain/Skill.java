package com.intelligentallocator.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A catalogue skill (imported from ESCO and O*NET). Read-only for the application; the importer writes it with JDBC batches. */
@Entity
@Table(name = "skills")
@Getter @Setter @NoArgsConstructor
public class Skill {
    @Id
    private Long id;
    @Column(nullable = false)
    private String label;
    @Column(name = "label_key", nullable = false)
    private String labelKey;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private SkillKind kind;
    private String category;
    @Column(columnDefinition = "text")
    private String description;
    @Column(name = "esco_uri", length = 120)
    private String escoUri;
    @Column(name = "onet_key")
    private String onetKey;
    @Column(name = "reuse_level", length = 40)
    private String reuseLevel;
    @Column(name = "is_hot", nullable = false)
    private boolean hot;
    @Column(nullable = false)
    private int popularity;
    /** In the computing scope (see CatalogQuality): the only skills that are offered, searched and found in documents. */
    @Column(name = "is_cs", nullable = false)
    private boolean cs;
}
