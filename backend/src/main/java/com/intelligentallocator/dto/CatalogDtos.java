package com.intelligentallocator.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public final class CatalogDtos {
    private CatalogDtos() {}

    public record SkillHitOut(long id, String label, String kind, String category, double score, String matched, String matchedAlias) {}
    public record RelatedSkillOut(long id, String label, String kind, double strength) {}
    public record SkillDetailOut(long id, String label, String kind, String category, String description, List<RelatedSkillOut> related) {}
    public record ExtractIn(@NotNull @Size(max = 100_000) String text) {}
    public record ExtractedSkillOut(long skillId, String label, String kind, String mention, int count) {}
    public record DatasetOut(String dataset, String version, String sourceFile, String sha256, String license, int recordCount, LocalDateTime importedAt) {}
    public record CatalogInfoOut(long skills, List<DatasetOut> datasets) {}
}
