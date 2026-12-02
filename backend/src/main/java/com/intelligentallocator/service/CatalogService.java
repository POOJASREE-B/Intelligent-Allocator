package com.intelligentallocator.service;

import com.intelligentallocator.catalog.SkillIndex;
import com.intelligentallocator.catalog.SkillIndexHolder;
import com.intelligentallocator.domain.CatalogMeta;
import com.intelligentallocator.dto.CatalogDtos.CatalogInfoOut;
import com.intelligentallocator.dto.CatalogDtos.DatasetOut;
import com.intelligentallocator.dto.CatalogDtos.ExtractedSkillOut;
import com.intelligentallocator.dto.CatalogDtos.RelatedSkillOut;
import com.intelligentallocator.dto.CatalogDtos.SkillDetailOut;
import com.intelligentallocator.dto.CatalogDtos.SkillHitOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.CatalogMetaRepository;
import com.intelligentallocator.repository.SkillRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The skills catalogue (ESCO + O*NET + GitHub Explore, narrowed to computing skills): which datasets it came from, search, detail, and recognising skills in free text. */
@Service
public class CatalogService {
    private final CatalogMetaRepository meta;
    private final SkillRepository skillRepo;
    private final SkillIndexHolder holder;

    public CatalogService(CatalogMetaRepository meta, SkillRepository skillRepo, SkillIndexHolder holder) {
        this.meta = meta;
        this.skillRepo = skillRepo;
        this.holder = holder;
    }

    /** Which verified datasets the catalogue was built from (file, checksum, licence). */
    @Transactional(readOnly = true)
    public CatalogInfoOut info() {
        List<DatasetOut> datasets = meta.findAllByOrderByDatasetAsc().stream().map(CatalogService::dataset).toList();
        return new CatalogInfoOut(skillRepo.countByCsTrue(), datasets);
    }

    private static DatasetOut dataset(CatalogMeta m) {
        return new DatasetOut(m.getDataset(), m.getVersion(), m.getSourceFile(), m.getSha256(), m.getLicense(), m.getRecordCount(), m.getImportedAt());
    }

    public List<SkillHitOut> search(String q, int limit, String kind) {
        return holder.get().search(q, limit, kind == null ? null : Set.of(kind)).stream()
            .map(h -> new SkillHitOut(h.id(), h.label(), h.kind(), h.category(), h.score(), h.matched(), h.matchedAlias())).toList();
    }

    @Transactional(readOnly = true)
    public SkillDetailOut detail(long id) {
        SkillIndex index = holder.get();
        SkillIndex.SkillInfo info = index.skills.get(id);
        if (info == null) throw ApiException.notFound("Skill not found");
        String description = skillRepo.findById(id).map(s -> s.getDescription()).orElse(null);
        List<RelatedSkillOut> related = index.relatedSkills(id, 10).stream()
            .map(r -> new RelatedSkillOut(r.skill().id(), r.skill().label(), r.skill().kind(), Math.round(r.strength() * 1000.0) / 1000.0)).toList();
        return new SkillDetailOut(info.id(), info.label(), info.kind(), info.category(), description, related);
    }

    /** Recognise catalogue skills in free text (e.g. a problem description) so a tech stack can be suggested. */
    public List<ExtractedSkillOut> extract(String text) {
        SkillIndex index = holder.get();
        return index.extract(text, Set.of("transversal")).stream()
            .map(m -> {
                SkillIndex.SkillInfo info = index.skills.get(m.skillId());
                return new ExtractedSkillOut(info.id(), info.label(), info.kind(), m.text(), m.count());
            })
            .sorted(Comparator.comparingInt(ExtractedSkillOut::count).reversed().thenComparing(ExtractedSkillOut::label))
            .limit(40).toList();
    }
}
