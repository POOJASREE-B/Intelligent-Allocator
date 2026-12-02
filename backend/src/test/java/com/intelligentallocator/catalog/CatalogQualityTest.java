package com.intelligentallocator.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.intelligentallocator.domain.SkillKind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The quality gate that keeps the computing catalogue to real technical skills (port of the FastAPI test_catalog_quality.py). */
class CatalogQualityTest {
    private static CatalogImporter.Draft d(String label, SkillKind kind, boolean esco, int popularity) {
        CatalogImporter.Draft x = new CatalogImporter.Draft(label, kind);
        if (esco) x.escoUri = "uri:" + label;
        x.cs = true;
        x.popularity = popularity;
        return x;
    }

    private static CatalogImporter.Draft d(String label) { return d(label, SkillKind.KNOWLEDGE, false, 0); }

    @Test
    void aTaskPhraseFoldsIntoTheSkillItNames() {
        var ml = d("machine learning");
        var task = d("utilise machine learning", SkillKind.SKILL, true, 0);
        var outcome = CatalogQuality.apply(new ArrayList<>(List.of(ml, task)));
        assertThat(task.cs).isFalse();
        assertThat(ml.cs).isTrue();
        assertThat(outcome.stats().get("statements_folded")).isEqualTo(1);
        assertThat(ml.aliases.values()).contains("utilise machine learning");
    }

    @Test
    void taskPhrasesThatNameNoSkillLeaveAndATechnicalOneIsRenamed() {
        List<CatalogImporter.Draft> junk = new ArrayList<>();
        for (String t : new String[] {"manage donor database", "use CAD for soles", "gather data", "operate scanner"}) junk.add(d(t, SkillKind.SKILL, true, 0));
        var kept = d("perform data cleansing", SkillKind.SKILL, true, 0);
        List<CatalogImporter.Draft> all = new ArrayList<>(junk);
        all.add(kept);
        CatalogQuality.apply(all);
        assertThat(junk).noneMatch(x -> x.cs);
        assertThat(kept.cs).isTrue();
        assertThat(kept.label).isEqualTo("Data cleansing");
        assertThat(kept.kind).isEqualTo(SkillKind.KNOWLEDGE);
    }

    @Test
    void sectorSoftwareAndGamesAreRemovedButRealTechnologyStays() {
        List<CatalogImporter.Draft> items = new ArrayList<>();
        for (String t : new String[] {"aquaculture production planning software", "specialised astrology software", "beat-em-up", "Geometry Dash", "Blackboard software", "footwear CAD"}) items.add(d(t));
        var keep = d("Kubernetes", SkillKind.TECHNOLOGY, false, 0);
        items.add(keep);
        CatalogQuality.apply(items);
        assertThat(items.subList(0, 6)).noneMatch(x -> x.cs);
        assertThat(keep.cs).isTrue();
    }

    @Test
    void aGenericSoftwareClassGoesButABrandKeepsItsShortName() {
        var generic = d("Data entry software", SkillKind.TECHNOLOGY, false, 0);
        var brand = d("Informatica software", SkillKind.TECHNOLOGY, false, 0);
        CatalogQuality.apply(new ArrayList<>(List.of(generic, brand)));
        assertThat(generic.cs).isFalse();
        assertThat(brand.cs).isTrue();
        assertThat(brand.aliases.values()).contains("Informatica");
    }

    @Test
    void aLongFormMergesIntoTheAcronymAndAcronymsAreOnlyTakenFromTheEnd() {
        var longForm = d("Cascading style sheets CSS", SkillKind.TECHNOLOGY, false, 300);
        var shortForm = d("CSS");
        CatalogQuality.apply(new ArrayList<>(List.of(longForm, shortForm)));
        assertThat(shortForm.cs).isTrue();
        assertThat(longForm.cs).isFalse();
        assertThat(shortForm.popularity).isEqualTo(300);
        assertThat(shortForm.aliases.values()).contains("Cascading style sheets");

        var mq = d("IBM WebSphere MQ", SkillKind.TECHNOLOGY, false, 0);
        var vba = d("Microsoft Visual Basic for Applications VBA", SkillKind.TECHNOLOGY, false, 0);
        var base = d("IBM WebSphere", SkillKind.TECHNOLOGY, false, 0);
        CatalogQuality.apply(new ArrayList<>(List.of(mq, vba, base)));
        assertThat(mq.cs).as("MQ is part of a product name, not an acronym").isTrue();
        assertThat(base.cs).isTrue();
        assertThat(vba.aliases.values()).contains("VBA");
    }

    @Test
    void spellingAndPluralVariantsBecomeOneSkill() {
        assertThat(CatalogQuality.foldKey("search engine optimisation")).isEqualTo(CatalogQuality.foldKey("Search engine optimization"));
        assertThat(CatalogQuality.foldKey("algorithms")).isEqualTo(CatalogQuality.foldKey("Algorithm"));
        assertThat(CatalogQuality.foldKey("Business")).isNotEqualTo(CatalogQuality.foldKey("Busines x"));
        var plural = d("algorithms", SkillKind.KNOWLEDGE, false, 2);
        var singular = d("Algorithm");
        var outcome = CatalogQuality.apply(new ArrayList<>(List.of(plural, singular)));
        assertThat(plural.cs).isNotEqualTo(singular.cs);
        assertThat(outcome.stats().get("duplicates")).isEqualTo(1);
    }

    @Test
    void everydayWordsAreFoundByTheFrequencyTableNotByAHandWrittenList() {
        assertThat(Ambiguity.tier("go")).isEqualTo(2);
        assertThat(Ambiguity.tier("r")).isEqualTo(2);
        assertThat(Ambiguity.tier("design")).isEqualTo(2);
        assertThat(Ambiguity.tier("docker")).isEqualTo(0);
        assertThat(Ambiguity.tier("swift")).isEqualTo(1);
    }
}
