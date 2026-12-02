package com.intelligentallocator.blueprint;

import java.util.List;

/**
 * A delivery plan for one project: what kind of project it is, the features with their priority and order, phases of steps with hours, a "done when" line
 * and reference links, and the recommended working hours.
 */
public record Blueprint(String archetype, List<Feature> features, List<Phase> phases, double subtotalHours, double contingencyHours, double totalHours, double hoursPerPerson,
                        int recommendedHoursPerWeek, int recommendedWeeks, Integer windowWeeks, boolean fitsWindow, List<String> notes, String basis) {

    public record Source(String title, String url, String why) {}

    /** priority is ESSENTIAL (groundwork every project needs), MUST, SHOULD or COULD; rank 0..3 follows it, and the last ones are dropped first when time is short. */
    public record Step(String id, String phase, String title, String description, String doneWhen, double hours, String priority, List<Source> sources) {}

    public record Phase(String key, String name, String goal, double hours, List<Step> steps) {}

    /** priority is MUST, SHOULD, COULD or WONT; {@code included} is false for what the time cannot hold (and always for WONT); {@code note} says why it sits where it does. */
    public record Feature(String title, String priority, double hours, boolean risky, List<String> dependsOn, boolean included, String note) {}

    public List<Step> steps() { return phases.stream().flatMap(p -> p.steps().stream()).toList(); }

    public static int rank(String priority) {
        return switch (priority == null ? "MUST" : priority) { case "ESSENTIAL" -> 0; case "MUST" -> 1; case "SHOULD" -> 2; default -> 3; };
    }
}
