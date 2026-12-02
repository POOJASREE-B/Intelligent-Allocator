package com.intelligentallocator.service;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Proposes the work of a week and the days inside it, and says why. Pure arithmetic over numbers handed in, so every proposal can be reproduced
 * and tested without a database.
 *
 * <p>What is measured and what is a starting assumption:
 * <ul>
 *   <li><b>How long this person's tasks really take</b> is learned from their own check-ins (hours spent against hours estimated), shrunk
 *       towards the same figure for everyone while they have few finished tasks, and towards 1.0 while nobody has any.</li>
 *   <li><b>How much more a MUST requirement deserves than a NICE one</b> is learned from the goals this employer has set before; with no history it
 *       is a starting value (3 : 1) and the explanation says so.</li>
 *   <li>The gap between the level a requirement needs and the level the employee has comes from the profile; work already put into a requirement
 *       comes from finished tasks. Nothing else is assumed.</li>
 * </ul>
 */
public final class WeekPlanner {
    private WeekPlanner() {}

    public static final int STEP = 15;
    public static final int MIN_GOAL_MINUTES = 60;
    public static final double PRIOR_MUST_OVER_NICE = 3.0;
    static final double WEIGHT_SHRINK = 10, OWN_SHRINK = 5, GLOBAL_SHRINK = 10, MIN_FACTOR = 0.5, MAX_FACTOR = 3.0;

    // ------------------------------------------------------------------------------------------------ inputs
    public record Req(long id, String label, String importance, int minLevel, int level, int doneMinutes) {
        public int gap() { return Math.max(0, minLevel - level); }
    }

    /** What an employer has actually assigned before, per importance: mean minutes per goal and how many goals. */
    public record Observed(String importance, double meanMinutes, int n) {}

    public record Weights(double mustOverNice, int goalsSeen, String evidence) {
        public double of(String importance) { return "MUST".equals(importance) ? mustOverNice : 1.0; }
    }

    /** Hours-spent / hours-estimated, with where the figure comes from. */
    public record Calibration(double factor, int ownTasks, int allTasks, String evidence) {}

    // ------------------------------------------------------------------------------------------------ learning
    public static Weights learnWeights(List<Observed> history) {
        Observed must = null, nice = null;
        for (Observed o : history) { if ("MUST".equals(o.importance())) must = o; else if ("NICE".equals(o.importance())) nice = o; }
        if (must == null || nice == null || must.n() == 0 || nice.n() == 0 || nice.meanMinutes() <= 0 || must.meanMinutes() <= 0) {
            int seen = (must == null ? 0 : must.n()) + (nice == null ? 0 : nice.n());
            return new Weights(PRIOR_MUST_OVER_NICE, seen, "Starting value " + PRIOR_MUST_OVER_NICE + " : 1. It is replaced by what you assign once you have set weekly goals for both MUST and NICE requirements.");
        }
        double observed = must.meanMinutes() / nice.meanMinutes();
        int effective = Math.min(must.n(), nice.n());
        double learned = Math.exp((effective * Math.log(observed) + WEIGHT_SHRINK * Math.log(PRIOR_MUST_OVER_NICE)) / (effective + WEIGHT_SHRINK));
        learned = Math.max(1.0, Math.min(10.0, learned));
        return new Weights(learned, must.n() + nice.n(), "Learned from " + (must.n() + nice.n()) + " goals you set: MUST goals got " + f1(observed) + "x the minutes of NICE ones; blended with the starting value "
            + PRIOR_MUST_OVER_NICE + " in proportion to how few goals there are (" + effective + " per kind).");
    }

    /** @param own pairs of {estimated minutes, actual minutes} of this employee's finished tasks; @param everyone the same for all employees */
    public static Calibration calibrate(List<double[]> own, List<double[]> everyone) {
        double global = shrunk(everyone, GLOBAL_SHRINK, 1.0);
        double factor = shrunk(own, OWN_SHRINK, global);
        factor = Math.max(MIN_FACTOR, Math.min(MAX_FACTOR, factor));
        String evidence;
        if (own.isEmpty()) evidence = everyone.isEmpty() ? "No finished tasks yet, so no correction (1.0x) is applied." : "No finished tasks of yours yet; using the average of " + everyone.size() + " finished tasks (" + f2(global) + "x).";
        else evidence = "Your " + own.size() + " finished task" + (own.size() == 1 ? "" : "s") + " took " + f2(rawMean(own)) + "x their estimates; blended with " + f2(global) + "x for everyone, giving " + f2(factor) + "x.";
        return new Calibration(factor, own.size(), everyone.size(), evidence);
    }

    private static double rawMean(List<double[]> pairs) {
        double sum = 0; int n = 0;
        for (double[] p : pairs) if (p[0] > 0 && p[1] > 0) { sum += Math.log(p[1] / p[0]); n++; }
        return n == 0 ? 1.0 : Math.exp(sum / n);
    }

    /** Geometric mean of actual/estimated, pulled towards {@code prior} by {@code k} imaginary tasks. */
    private static double shrunk(List<double[]> pairs, double k, double prior) {
        double sum = 0; int n = 0;
        for (double[] p : pairs) if (p[0] > 0 && p[1] > 0) { sum += Math.log(p[1] / p[0]); n++; }
        return Math.exp((sum + k * Math.log(prior)) / (n + k));
    }

    // ------------------------------------------------------------------------------------------------ the week
    public record GoalProposal(long requirementId, String requirement, String importance, String title, String description, int targetMinutes, int rank, double share, String rationale) {}

    public record WeekProposal(LocalDate weekStart, int capacityMinutes, List<GoalProposal> goals, List<String> leftForLater, String flow, Weights weights, Calibration calibration) {}

    /**
     * @param capacityMinutes minutes the employee can give this week (working days left in the allocation's period times the daily allowance)
     * @param fullWeekMinutes the agreed weekly hours in minutes, used to discount work already invested
     */
    public static WeekProposal proposeWeek(LocalDate weekStart, int capacityMinutes, int fullWeekMinutes, String problemTitle, List<Req> requirements, Weights weights, Calibration calibration) {
        int capacity = capacityMinutes / STEP * STEP;
        List<String> later = new ArrayList<>();
        if (capacity < MIN_GOAL_MINUTES || requirements.isEmpty()) {
            return new WeekProposal(weekStart, Math.max(0, capacity), List.of(), later, requirements.isEmpty() ? "The problem lists no requirements, so there is nothing to plan from." : "Only " + g(capacity / 60.0) + " h are free this week, too little for a goal.", weights, calibration);
        }
        record Scored(Req r, double weight, double discount, double score) {}
        List<Scored> pool = new ArrayList<>();
        for (Req r : requirements) {
            double w = weights.of(r.importance());
            double discount = 1.0 + r.doneMinutes() / (double) Math.max(1, fullWeekMinutes);
            pool.add(new Scored(r, w, discount, w * (1 + r.gap()) / discount));
        }
        pool.sort(Comparator.comparingDouble((Scored s) -> -s.score()).thenComparingLong(s -> s.r().id()));
        int keep = Math.min(pool.size(), Math.max(1, capacity / MIN_GOAL_MINUTES));
        List<Scored> chosen = new ArrayList<>(pool.subList(0, keep));
        // Drop the lowest scorer until every goal gets at least an hour.
        while (chosen.size() > 1) {
            double total = chosen.stream().mapToDouble(Scored::score).sum();
            Scored last = chosen.get(chosen.size() - 1);
            if (capacity * last.score() / total >= MIN_GOAL_MINUTES) break;
            chosen.remove(chosen.size() - 1);
        }
        for (Scored s : pool) if (!chosen.contains(s)) later.add(s.r().label() + " (score " + f1(s.score()) + ")");
        double total = chosen.stream().mapToDouble(Scored::score).sum();
        int[] minutes = new int[chosen.size()];
        double[] remainder = new double[chosen.size()];
        int assigned = 0;
        for (int i = 0; i < chosen.size(); i++) {
            double exact = capacity * chosen.get(i).score() / total;
            minutes[i] = (int) (exact / STEP) * STEP;
            remainder[i] = exact - minutes[i];
            assigned += minutes[i];
        }
        while (assigned + STEP <= capacity) {
            int best = 0;
            for (int i = 1; i < chosen.size(); i++) if (remainder[i] > remainder[best]) best = i;
            minutes[best] += STEP; remainder[best] -= STEP; assigned += STEP;
        }
        List<GoalProposal> goals = new ArrayList<>();
        StringBuilder flow = new StringBuilder();
        for (int i = 0; i < chosen.size(); i++) {
            Scored s = chosen.get(i);
            Req r = s.r();
            double share = s.score() / total;
            String title = r.gap() > 0 ? "Close the gap in " + r.label() + " (level " + r.level() + " to " + r.minLevel() + ")" : "Apply " + r.label() + " to the project";
            String description = (r.gap() > 0 ? "Bring " + r.label() + " from level " + r.level() + " up to the level " + r.minLevel() + " this project asks for, then use it on " : "Use your " + r.label() + " (level " + r.level() + ", the project asks for " + r.minLevel() + ") on ")
                + "\"" + problemTitle + "\".";
            StringBuilder why = new StringBuilder();
            why.append(r.label()).append(" is a ").append(r.importance()).append(" requirement (weight ").append(f1(s.weight())).append("). ");
            why.append("It needs level ").append(r.minLevel()).append(" and the profile says ").append(r.level() == 0 ? "no level yet" : "level " + r.level()).append(", a gap of ").append(r.gap()).append(", so its score is ")
                .append(f1(s.weight())).append(" x (1 + ").append(r.gap()).append(")");
            if (s.discount() > 1.0001) why.append(" / ").append(f2(s.discount())).append(" for the ").append(g(r.doneMinutes() / 60.0)).append(" h already put into it");
            why.append(" = ").append(f1(s.score())).append(". ");
            why.append("That is ").append(Math.round(share * 100)).append("% of the week's total score ").append(f1(total)).append(", so it gets ").append(Math.round(share * 100)).append("% of ")
                .append(g(capacity / 60.0)).append(" h = ").append(g(minutes[i] / 60.0)).append(" h. ");
            why.append("Placed ").append(ordinal(i + 1)).append(" because the highest score goes first, while the week is fresh. ");
            why.append("Its daily tasks are sized at ").append(g(Math.max(STEP, Math.floor(minutes[i] / calibration.factor() / STEP) * STEP) / 60.0)).append(" h of estimates: ").append(calibration.evidence());
            goals.add(new GoalProposal(r.id(), r.label(), r.importance(), title, description, minutes[i], i + 1, share, why.toString()));
            if (i > 0) flow.append(" -> ");
            flow.append(r.label()).append(" (").append(g(minutes[i] / 60.0)).append(" h)");
        }
        String summary = "Order of work: " + flow + ". Scores weigh importance by what you have assigned before (" + weights.evidence() + ")"
            + (later.isEmpty() ? "." : ". Left for later weeks, because this week's hours cannot give each of them an hour: " + String.join(", ", later) + ".");
        return new WeekProposal(weekStart, capacity, goals, later, summary, weights, calibration);
    }

    // ------------------------------------------------------------------------------------------------ the days
    public record Room(LocalDate date, int freeMinutes) {}

    public record TaskProposal(String title, String description, LocalDate date, int minutes, String rationale) {}

    public record DayPlan(List<TaskProposal> tasks, int unplacedMinutes, int estimateMinutes, String note) {}

    /**
     * Splits a weekly goal into tasks on the days that still have room. Study comes before practice when there is a gap, and the sizes of the
     * estimates are the goal's minutes divided by how much longer this person's tasks run than they estimate.
     */
    public static DayPlan proposeDays(String requirement, String problemTitle, int targetMinutes, int gap, int level, int minLevel, List<Room> rooms, Calibration calibration, int typicalMinutes) {
        int estimate = Math.max(STEP, (int) Math.floor(targetMinutes / calibration.factor() / STEP) * STEP);
        int study = gap > 0 ? Math.max(STEP, (int) Math.round(estimate * (gap / (gap + 2.0)) / STEP) * STEP) : 0;
        study = Math.min(study, Math.max(0, estimate - STEP));
        int[] phase = {study, estimate - study};                     // minutes still to place: [study, apply]
        List<TaskProposal> out = new ArrayList<>();
        int maxFree = rooms.stream().mapToInt(Room::freeMinutes).max().orElse(0);
        // One task per kind of work per day, unless this person usually writes smaller tasks (their median estimate, learned from their plans).
        int chunk = Math.max(30, typicalMinutes > 0 ? Math.min(typicalMinutes, Math.max(30, maxFree)) : maxFree);
        chunk = chunk / STEP * STEP;
        int[] part = {0, 0};
        for (Room room : rooms) {
            int free = room.freeMinutes() / STEP * STEP;
            while (free >= STEP && (phase[0] > 0 || phase[1] > 0)) {
                int p = phase[0] > 0 ? 0 : 1;
                int size = Math.min(Math.min(chunk, free), phase[p]);
                if (size < STEP) break;
                part[p]++;
                String title = (p == 0 ? "Study " + requirement + " (level " + level + " to " + minLevel + ")" : "Apply " + requirement + " on the project") + (part[p] > 1 || phase[p] > size ? ", part " + part[p] : "");
                String description = p == 0 ? "Learn and practise " + requirement + " until you can use it at level " + minLevel + "." : "Use " + requirement + " on \"" + problemTitle + "\" and note what you finished.";
                String why = dayName(room.date()) + " has " + g(room.freeMinutes() / 60.0) + " h free. "
                    + (p == 0 ? "Study comes before practice because you are " + gap + " level" + (gap == 1 ? "" : "s") + " below the " + minLevel + " the project needs." : (gap > 0 ? "Practice follows the study tasks." : "You already have the level, so the time goes straight into practice."));
                out.add(new TaskProposal(title, description, room.date(), size, why));
                phase[p] -= size; free -= size;
            }
        }
        int left = phase[0] + phase[1];
        String note = "Estimates add up to " + g(estimate / 60.0) + " h for a goal of " + g(targetMinutes / 60.0) + " h: " + calibration.evidence()
            + (left > 0 ? " " + g(left / 60.0) + " h of it did not fit on the free days this week; add them next week or free up time." : "");
        return new DayPlan(out, left, estimate, note);
    }

    // ------------------------------------------------------------------------------------------------ small helpers
    static String dayName(LocalDate d) { return d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + d; }
    static String ordinal(int n) { return switch (n) { case 1 -> "first"; case 2 -> "second"; case 3 -> "third"; default -> n + "th"; }; }
    static String f1(double v) { return String.format(Locale.ROOT, "%.1f", v); }
    static String f2(double v) { return String.format(Locale.ROOT, "%.2f", v); }
    /** 4.0 -> "4", 2.5 -> "2.5". */
    static String g(double v) {
        double r = Math.round(v * 100) / 100.0;
        if (r == Math.rint(r)) return String.valueOf((long) r);
        String t = String.format(Locale.ROOT, "%.2f", r);
        return t.replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    public static Map<String, Object> asMap(Weights w, Calibration c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("must_over_nice", Math.round(w.mustOverNice() * 100) / 100.0);
        m.put("goals_seen", w.goalsSeen());
        m.put("weights_evidence", w.evidence());
        m.put("duration_factor", Math.round(c.factor() * 100) / 100.0);
        m.put("own_finished_tasks", c.ownTasks());
        m.put("all_finished_tasks", c.allTasks());
        m.put("duration_evidence", c.evidence());
        return m;
    }
}
