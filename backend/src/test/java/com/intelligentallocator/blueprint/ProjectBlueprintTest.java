package com.intelligentallocator.blueprint;

import static org.junit.jupiter.api.Assertions.*;

import com.intelligentallocator.blueprint.Blueprint.Source;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProjectBlueprintTest {
    private static final ProjectBlueprint.Sources NONE = new ProjectBlueprint.Sources() {
        public List<Source> forStep(String id) { return List.of(new Source("Doc for " + id, "https://example.org/" + id, "why")); }
        public List<Source> forSkill(String label) { return List.of(new Source(label + " docs", "https://example.org/skill/" + label, "why")); }
    };
    private static final String BRIEF = """
        Build an order tracking web app for a small shop.
        - Customers sign in and see their orders
        - Staff upload a CSV of new orders and export reports
        - Email notifications when an order ships
        - Secure it and package it with Docker
        """;

    private static Blueprint make(String description, int team, int hours, LocalDate s, LocalDate e, List<ProjectBlueprint.Req> reqs) {
        return ProjectBlueprint.generate(new ProjectBlueprint.Input("Orders", description, reqs, team, hours, s, e), NONE);
    }

    @Test
    void theFeaturesAreTheThingsAskedForNotTheWayOfWorkingOrTheIntroduction() {
        List<String> f = ProjectBlueprint.features(BRIEF);
        assertEquals(3, f.size(), f.toString());
        assertTrue(f.stream().noneMatch(x -> x.toLowerCase().startsWith("secure")), "securing and packaging are phases, not features");
        assertTrue(f.get(0).startsWith("Customers sign in"));
    }

    @Test
    void aBriefWithNoFeaturesStillGivesOneAndNeverMoreThanEight() {
        assertEquals(1, ProjectBlueprint.features("").size());
        assertEquals(1, ProjectBlueprint.features(null).size());
        String many = String.join("\n", java.util.stream.IntStream.rangeClosed(1, 20).mapToObj(i -> "- Feature number " + i + " does something useful").toList());
        assertEquals(ProjectBlueprint.MAX_FEATURES, ProjectBlueprint.features(many).size());
    }

    @Test
    void everyBlueprintHasTheSixPhasesInOrderAndTheStepsAddUp() {
        Blueprint b = make(BRIEF, 1, 20, LocalDate.of(2026, 11, 23), LocalDate.of(2027, 1, 15), List.of(new ProjectBlueprint.Req("Java", true, 3)));
        assertEquals(List.of("structure", "features", "build", "quality", "release", "handover"), b.phases().stream().map(Blueprint.Phase::key).toList());
        assertEquals("structure", b.steps().get(0).phase());
        assertEquals(b.steps().stream().mapToDouble(Blueprint.Step::hours).sum(), b.subtotalHours(), 0.01);
        assertEquals(b.subtotalHours() * 0.15, b.contingencyHours(), 0.02);
        assertEquals(b.subtotalHours() + b.contingencyHours(), b.totalHours(), 0.02);
        assertTrue(b.steps().stream().allMatch(s -> s.hours() >= 0.25 && s.hours() * 4 == Math.rint(s.hours() * 4)), "quarter hours");
        assertTrue(b.steps().stream().allMatch(s -> !s.doneWhen().isBlank() && !s.sources().isEmpty()), "each step says when it is done and has a reference");
        assertEquals(3, b.phases().get(2).steps().size(), "one build step per feature");
    }

    @Test
    void theSameBriefAlwaysGivesTheSameBlueprint() {
        var reqs = List.of(new ProjectBlueprint.Req("Java", true, 3));
        assertEquals(make(BRIEF, 2, 12, null, null, reqs), make(BRIEF, 2, 12, null, null, reqs));
    }

    @Test
    void theRecommendedHoursFollowTheDatesAndAreFlaggedWhenAPersonCouldNotSustainThem() {
        Blueprint ok = make(BRIEF, 1, 20, LocalDate.of(2026, 11, 23), LocalDate.of(2027, 2, 12), List.of());
        assertEquals(12, ok.windowWeeks().intValue());
        assertTrue(ok.fitsWindow());
        assertTrue(ok.recommendedHoursPerWeek() >= 2);
        Blueprint tight = make(BRIEF, 1, 10, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 27), List.of());
        assertEquals(1, tight.windowWeeks().intValue());
        assertFalse(tight.fitsWindow());
        assertTrue(tight.recommendedHoursPerWeek() > ProjectBlueprint.MAX_SUSTAINED_HOURS_PER_WEEK);
        assertTrue(tight.notes().stream().anyMatch(n -> n.contains("more than a person can sustain")));
    }

    @Test
    void withoutDatesTheWeeksComeFromTheHoursGiven() {
        Blueprint b = make(BRIEF, 1, 10, null, null, List.of());
        assertNull(b.windowWeeks());
        assertEquals(10, b.recommendedHoursPerWeek());
        assertEquals((int) Math.ceil(b.hoursPerPerson() / 10), b.recommendedWeeks());
        assertTrue(b.fitsWindow());
    }

    @Test
    void moreThanOnePersonAddsCoordinationTimeButEachDoesLess() {
        Blueprint one = make(BRIEF, 1, 10, null, null, List.of());
        Blueprint three = make(BRIEF, 3, 10, null, null, List.of());
        assertEquals(one.totalHours(), three.totalHours(), 0.001, "the work itself does not change");
        assertTrue(three.hoursPerPerson() < one.hoursPerPerson());
        assertTrue(three.hoursPerPerson() > one.totalHours() / 3, "coordination is added");
        Blueprint crowd = make(BRIEF, 30, 10, null, null, List.of());
        assertEquals(one.totalHours() * 1.5 / 30, crowd.hoursPerPerson(), 0.02, "coordination is capped at +50%");
    }

    @Test
    void aTinyBriefGivesASmallButCompletePlan() {
        Blueprint b = make("Fix it", 1, 5, null, null, List.of());
        assertEquals(1, b.features().size());
        assertEquals(6, b.phases().size());
        assertTrue(b.totalHours() > 0 && b.totalHours() < 60);
    }

    @Test
    void harderFeaturesCostMoreAndTheEstimateIsExplained() {
        assertTrue(ProjectBlueprint.featureHours("Payments with login and reports and email") > ProjectBlueprint.featureHours("Show a list of shops"));
        assertEquals(ProjectBlueprint.FEATURE_HOURS * 2, ProjectBlueprint.featureHours("api payment login report dashboard email search upload export"), 1e-9, "capped at double");
        Blueprint b = make(BRIEF, 1, 10, null, null, List.of());
        assertTrue(b.basis().contains("Estimate by rule, not measurement"));
    }

    @Test
    void mustHaveSkillsAddSetUpTimeAndAppearInTheScaffoldStep() {
        Blueprint without = make(BRIEF, 1, 10, null, null, List.of());
        Blueprint with = make(BRIEF, 1, 10, null, null, List.of(new ProjectBlueprint.Req("Java", true, 5), new ProjectBlueprint.Req("MySQL", true, 3)));
        assertTrue(with.totalHours() > without.totalHours());
        assertTrue(with.steps().stream().filter(s -> s.id().equals("scaffold")).findFirst().orElseThrow().title().contains("Java, MySQL"));
        Blueprint huge = make(BRIEF, 1, 10, null, null, java.util.stream.IntStream.range(0, 30).mapToObj(i -> new ProjectBlueprint.Req("S" + i, true, 5)).toList());
        double setup = huge.steps().stream().filter(s -> s.id().equals("scaffold")).findFirst().orElseThrow().hours();
        assertTrue(setup <= 14.0, "set-up time is capped at 12 h on top of 2: " + setup);
    }

    private static List<String> titles(Blueprint b) { return b.features().stream().filter(Blueprint.Feature::included).map(Blueprint.Feature::title).toList(); }
    private static Blueprint.Feature feature(Blueprint b, String start) { return b.features().stream().filter(f -> f.title().startsWith(start)).findFirst().orElseThrow(); }

    @Test
    void prioritiesWrittenInTheBriefAreRespected() {
        String brief = "- Users sign in and see their orders (must)\n- Staff export reports of orders\n- [Optional] Dark mode for the whole app\n- Social sharing buttons, won't have this time";
        Blueprint b = make(brief, 1, 20, null, null, List.of());
        assertEquals("MUST", feature(b, "Users sign in").priority());
        assertEquals("MUST", feature(b, "Staff export").priority(), "an unmarked line is a must when others are marked");
        assertEquals("COULD", feature(b, "Dark mode").priority());
        assertEquals("Dark mode for the whole app", feature(b, "Dark mode").title(), "the mark is not part of the title");
        assertEquals("WONT", feature(b, "Social sharing").priority());
        assertFalse(feature(b, "Social sharing").included());
        assertEquals(3, b.phases().get(2).steps().size(), "Won't-have gets no build step: " + b.phases().get(2).steps().stream().map(Blueprint.Step::title).toList());
    }

    @Test
    void withNoMarksTheListIsSplitSixtyTwentyTwentyByEffort() {
        String brief = "- First thing to build here\n- Second thing to build here\n- Third thing to build here\n- Fourth thing to build here\n- Fifth thing to build here";
        Blueprint b = make(brief, 1, 20, null, null, List.of());
        List<String> p = b.features().stream().map(Blueprint.Feature::priority).toList();
        assertEquals(List.of("MUST", "MUST", "MUST", "SHOULD", "COULD"), p);
        assertTrue(b.notes().stream().anyMatch(n -> n.contains("60% must")));
        assertEquals(List.of("MUST", "MUST"), make("- Only thing number one here\n- Only thing number two here", 1, 20, null, null, List.of()).features().stream().map(Blueprint.Feature::priority).toList(), "two features are both musts: nothing to cut");
    }

    @Test
    void whatAFeatureNeedsIsBuiltFirstAndInheritsItsImportance() {
        String brief = "- Staff export reports of orders (must)\n- Admin manages products (optional)\n- Customers sign in and see their orders (optional)";
        Blueprint b = make(brief, 1, 20, null, null, List.of());
        List<String> order = titles(b);
        assertTrue(order.indexOf("Customers sign in and see their orders") < order.indexOf("Admin manages products"), "sign-in before what needs it: " + order);
        assertTrue(order.indexOf("Admin manages products") < order.indexOf("Staff export reports of orders"), "data before the report: " + order);
        assertEquals("MUST", feature(b, "Admin manages").priority(), "a provider takes the priority of what needs it");
        assertEquals("MUST", feature(b, "Customers sign in").priority());
        assertTrue(feature(b, "Staff export").dependsOn().contains("Admin manages products"));
    }

    @Test
    void mustComesBeforeShouldBeforeCouldWhenNothingForcesAnOrder() {
        String brief = "- Dark mode for the whole app (optional)\n- Show a list of shops (should)\n- Show a map of the shops (must)";
        assertEquals(List.of("Show a map of the shops", "Show a list of shops", "Dark mode for the whole app"), titles(make(brief, 1, 20, null, null, List.of())));
    }

    @Test
    void theRiskiestMustFeatureGetsAProofOfConceptBeforeItIsBuilt() {
        String brief = "- Customers pay online with Stripe (must)\n- Show a list of shops (must)\n- Fancy animations (optional with payments)";
        Blueprint b = make(brief, 1, 20, null, null, List.of());
        var build = b.phases().get(2).steps();
        assertTrue(build.get(0).title().startsWith("De-risk first"), build.get(0).title());
        assertTrue(feature(b, "Customers pay").risky());
        assertEquals(1, (int) build.stream().filter(x -> x.title().startsWith("De-risk first")).count(), "a Could item gets no proof of concept");
    }

    @Test
    void whenTheTimeIsShortTheCouldAndShouldItemsAreLeftForNextTimeAndTheMustItemsStay() {
        String brief = "- Customers sign in and see their orders (must)\n- Staff export reports of orders (must)\n- Email notifications when an order ships (should)\n- Dark mode for the whole app (optional)";
        Blueprint roomy = make(brief, 1, 20, LocalDate.of(2026, 11, 23), LocalDate.of(2027, 3, 26), List.of());
        assertTrue(roomy.features().stream().allMatch(Blueprint.Feature::included));
        Blueprint tight = make(brief, 1, 10, LocalDate.of(2026, 11, 23), LocalDate.of(2027, 1, 29), List.of());
        assertFalse(feature(tight, "Dark mode").included());
        assertTrue(feature(tight, "Customers sign in").included() && feature(tight, "Staff export").included(), "Must items are never left out");
        assertTrue(tight.totalHours() < roomy.totalHours());
        assertTrue(tight.notes().stream().anyMatch(n -> n.contains("Left for next time")));
        assertTrue(tight.phases().get(2).steps().stream().noneMatch(x -> x.title().contains("Dark mode")));
    }

    @Test
    void mustWorkThatCannotFitIsReportedNotHidden() {
        Blueprint b = make("- Customers sign in and see their orders (must)\n- Staff export reports of orders (must)", 1, 10, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 27), List.of());
        assertFalse(b.fitsWindow());
        assertEquals(2, titles(b).size(), "no Must item is dropped to make the numbers look good");
        assertTrue(b.notes().stream().anyMatch(n -> n.contains("Even the Must work needs")));
    }

    @Test
    void differentKindsOfProjectGetDifferentPlans() {
        Blueprint web = make("- Customers sign in and see their orders\n- Staff export reports of orders", 1, 20, null, null, List.of());
        Blueprint ml = make("- Clean the dataset of customers\n- Train a classification model to predict churn", 1, 20, null, null, List.of());
        Blueprint api = make("- REST endpoint to list orders\n- REST endpoint to create an order\n- webhook for shipped orders", 1, 20, null, null, List.of());
        Blueprint mobile = make("- Android app screen listing orders\n- Scan a barcode with the camera", 1, 20, null, null, List.of());
        assertEquals("Web application", web.archetype());
        assertEquals("Machine-learning project", ml.archetype());
        assertEquals("Backend service or API", api.archetype());
        assertEquals("Mobile app", mobile.archetype());
        java.util.function.Function<Blueprint, java.util.List<String>> ids = bp -> bp.steps().stream().map(Blueprint.Step::id).toList();
        assertTrue(ids.apply(ml).containsAll(List.of("ml-metric", "ml-data", "ml-eval", "ml-serve")) && !ids.apply(ml).contains("deploy"));
        assertTrue(ids.apply(api).contains("api-contract") && ids.apply(api).contains("api-load"));
        assertTrue(ids.apply(mobile).contains("mobile-devices") && ids.apply(mobile).contains("mobile-store"));
        assertFalse(ids.apply(web).contains("ml-metric") || ids.apply(web).contains("api-contract"));
        assertNotEquals(ids.apply(web), ids.apply(ml));
        assertTrue(ml.steps().stream().filter(x -> x.id().equals("skeleton")).findFirst().orElseThrow().title().startsWith("Baseline"));
    }

    @Test
    void everyPlanStartsWithAWalkingSkeletonBeforeAnyFeature() {
        Blueprint b = make(BRIEF, 1, 20, null, null, List.of());
        List<String> ids = b.steps().stream().map(Blueprint.Step::id).toList();
        assertTrue(ids.indexOf("skeleton") < ids.indexOf("build-1") && ids.indexOf("environments") < ids.indexOf("skeleton"));
    }

    @Test
    void everyBuildStepAndGroundworkStepCarriesAPriorityTheSchedulerCanUse() {
        Blueprint b = make(BRIEF, 1, 20, null, null, List.of());
        assertTrue(b.steps().stream().allMatch(x -> List.of("ESSENTIAL", "MUST", "SHOULD", "COULD").contains(x.priority())));
        assertTrue(b.steps().stream().filter(x -> x.id().equals("repo") || x.id().equals("docs")).allMatch(x -> x.priority().equals("ESSENTIAL")));
    }

    @Test
    void anEverythingWontHaveBriefStillGivesAUsablePlan() {
        Blueprint b = make("- Thing one is out of scope here\n- Thing two is out of scope here", 1, 20, null, null, List.of());
        assertEquals(1, titles(b).size());
        assertTrue(b.notes().stream().anyMatch(n -> n.contains("won't have")));
    }
}
