package com.intelligentallocator.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.intelligentallocator.catalog.SkillIndex.Alias;
import com.intelligentallocator.catalog.SkillIndex.SkillInfo;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Recognising skills in free text. The regression test is the first one: skills from O*NET have no reuse level, and that once crashed every upload. */
class SkillIndexTest {
    private static SkillIndex index() {
        List<SkillInfo> skills = List.of(new SkillInfo(1, "Python", "technology", "Software", 10, true, null), new SkillInfo(2, "Java", "technology", "Software", 10, true, null),
            new SkillInfo(3, "Communication", "skill", "Core", 5, false, "transversal"), new SkillInfo(4, "Spring Boot", "technology", "Software", 5, false, "sector-specific"));
        return new SkillIndex(skills, List.of(new Alias(1, "Python"), new Alias(2, "Java"), new Alias(3, "Communication"), new Alias(4, "Spring Boot")), List.of());
    }

    @Test
    void skillsWithoutAReuseLevelAreFoundAndDoNotCrashTheExclusionCheck() {
        var found = index().extract("Backend developer: Java, Spring Boot and Python. Python again.", Set.of("transversal"));
        assertThat(found).extracting(SkillIndex.Mention::skillId).containsExactlyInAnyOrder(1L, 2L, 4L);
        assertThat(found.stream().filter(m -> m.skillId() == 1L).findFirst().orElseThrow().count()).isEqualTo(2);
    }

    @Test
    void transversalSkillsAreLeftOutWhenAskedAndKeptWhenNot() {
        assertThat(index().extract("Strong communication and Java", Set.of("transversal"))).extracting(SkillIndex.Mention::skillId).containsExactly(2L);
        assertThat(index().extract("Strong communication and Java", Set.of())).extracting(SkillIndex.Mention::skillId).containsExactlyInAnyOrder(2L, 3L);
        assertThat(index().extract("Strong communication and Java", null)).hasSize(2);
    }

    @Test
    void textWithoutAnySkillGivesAnEmptyList() {
        assertThat(index().extract("Milk, eggs, bread and a birthday card.", Set.of("transversal"))).isEmpty();
        assertThat(index().extract("", Set.of("transversal"))).isEmpty();
    }

    // ---------------------------------------------------------------------------------------- skills in a person's document (stricter)
    private static SkillIndex documentIndex() {
        List<SkillInfo> skills = List.of(
            new SkillInfo(1, "Python", "technology", "Software", 10, true, null),
            new SkillInfo(2, "LinkedIn", "technology", "Social software", 3, false, null),
            new SkillInfo(3, "Monitoring", "knowledge", "O*NET knowledge", 100, false, null),
            new SkillInfo(4, "REDUCE", "technology", "Software", 1, false, null),
            new SkillInfo(5, "Forth", "technology", "Software", 1, false, null),
            new SkillInfo(6, "JavaScript", "technology", "Web", 10, true, null),
            new SkillInfo(7, "JavaScript Framework", "knowledge", "Web", 2, false, null),
            new SkillInfo(8, "traffic signs", "knowledge", "Transport", 2, false, "occupation-specific"),
            new SkillInfo(9, "Spring Boot", "technology", "Software", 5, false, null));
        List<Alias> aliases = List.of(new Alias(1, "Python"), new Alias(2, "LinkedIn"), new Alias(3, "Monitoring"), new Alias(4, "REDUCE"), new Alias(5, "Forth"),
            new Alias(6, "JavaScript"), new Alias(7, "JavaScript Framework"), new Alias(8, "traffic signs"), new Alias(9, "Spring Boot"));
        return new SkillIndex(skills, aliases, List.of());
    }

    private static List<Long> ids(String text) {
        return documentIndex().extractFromDocument(text).stream().map(SkillIndex.Mention::skillId).sorted().toList();
    }

    @Test
    void linksAndAddressesAreNotSkills() {
        assertThat(ids("Profile: https://www.linkedin.com/in/someone and someone@linkedin.com. Wrote Python code in Python.")).containsExactly(1L);
    }

    @Test
    void broadDescriptorsAreNotEvidenceOfASkill() {
        assertThat(ids("Responsible for monitoring of the team. Python, Python.")).containsExactly(1L);
    }

    @Test
    void aWordThatOnlySharesAStemWithASkillIsNotThatSkill() {
        assertThat(ids("We reduced costs and reduce waste. Python, Python.")).containsExactly(1L);
    }

    @Test
    void aNameNeverRunsAcrossALineOrAComma() {
        assertThat(ids("Languages: Java, JavaScript\nFrameworks: Spring Boot")).containsExactly(6L, 9L);
    }

    @Test
    void aWordInOrdinaryProseCountsOnlyWhenWrittenLikeANameOrRepeatedOrListed() {
        assertThat(ids("These are the terms set forth by the regulator.")).isEmpty();
        assertThat(ids("We wrote it in Forth for the controller.")).containsExactly(5L);
        assertThat(ids("forth and forth again")).containsExactly(5L);
        assertThat(ids("Skills\npython, forth, javascript")).containsExactly(1L, 5L, 6L);
    }

    @Test
    void aSeveralWordNameMustReadLikeTheNameNotJustShareStems() {
        assertThat(ids("The signs of traffic were signed off.")).isEmpty();
        assertThat(ids("Installed traffic signs on the road.")).containsExactly(8L);
    }

    @Test
    void ordinaryWordsMeasuredOnRealTextAreNotTakenAsSkillsOnTheirOwn() {
        SkillIndex index = documentIndex();
        index.setOrdinaryStems(Set.of(com.intelligentallocator.util.TextNorm.stem("python")));
        assertThat(index.extractFromDocument("Python, Python, Java")).isEmpty();
    }

    // ---------------------------------------------------------------------------------------- everyday-word names (Go, R, Swift, Rust, Spark, Design)
    private static List<String> found(String text) {
        List<SkillInfo> skills = new java.util.ArrayList<>();
        List<Alias> aliases = new java.util.ArrayList<>();
        long id = 1;
        for (String n : new String[] {"Go", "R", "C", "Swift", "Rust", "Python", "Machine learning", "Spark", "Design", "Java", "SQL", "Docker"}) {
            skills.add(new SkillInfo(id, n, "technology", "Software", 5, false, null));
            aliases.add(new Alias(id, n));
            id++;
        }
        aliases.add(new Alias(7, "utilise machine learning"));
        SkillIndex index = new SkillIndex(skills, aliases, List.of());
        return index.extractFromDocument(text).stream().map(m -> index.skills.get(m.skillId()).label()).sorted().toList();
    }

    @Test
    void everydayWordsInOrdinaryWritingAreNotSkills() {
        assertThat(found("I like to Go to the market with my team. Vitamin C and Plan B. R&D department. A swift reply. Rust on the car. Spark of joy. A good design.")).isEmpty();
        assertThat(found("go go go! r r r")).isEmpty();
    }

    @Test
    void goRAndCAreFoundOnlyWithASkillsContext() {
        assertThat(found("Skills: Go, Python, Docker")).containsExactly("Docker", "Go", "Python");
        assertThat(found("Languages: C, Go, R, Python")).containsExactly("C", "Go", "Python", "R");
        assertThat(found("Built a service written in Go using Docker.")).containsExactly("Docker", "Go");
    }

    @Test
    void aCapitalInsideASentenceMakesAFamiliarWordASkillButASentenceStartDoesNot() {
        assertThat(found("I rewrote the parser in Rust last year.")).containsExactly("Rust");
        assertThat(found("Fluent in Swift, Kotlin and Java")).containsExactly("Java", "Swift");
        assertThat(found("Rust on the car.")).isEmpty();
    }

    @Test
    void aTaskPhraseIsNotASkillButTheSkillInsideItIs() {
        assertThat(found("We utilise machine learning to improve outcomes.")).containsExactly("Machine learning");
        assertThat(found("Experience with machine learning, Python and Spark.")).containsExactly("Machine learning", "Python", "Spark");
    }
}
