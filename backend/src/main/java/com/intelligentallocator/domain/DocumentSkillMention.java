package com.intelligentallocator.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "document_skill_mentions", uniqueConstraints = @UniqueConstraint(name = "uq_document_skill", columnNames = {"document_id", "skill_id"}))
@Getter @Setter @NoArgsConstructor
public class DocumentSkillMention {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "document_id", nullable = false)
    private Long documentId;
    @Column(name = "skill_id", nullable = false)
    private Long skillId;
    @Column(nullable = false)
    private String mention;
    @Column(nullable = false)
    private int occurrences = 1;
}
