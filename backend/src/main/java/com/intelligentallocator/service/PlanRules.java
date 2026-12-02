package com.intelligentallocator.service;

import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.PlanTask;
import com.intelligentallocator.domain.TaskStatus;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.util.Hashes;
import java.time.DayOfWeek;
import java.time.LocalDate;
import com.intelligentallocator.blueprint.Blueprint;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The rules of a realistic plan, kept apart from the HTTP layer so they can be tested directly.
 * <ul>
 *   <li>A task is dated on a working day (Mon-Fri) inside the allocation's period, and not in the past: a plan describes work still to do.</li>
 *   <li>One day holds at most the allocation's weekly hours divided by five (the hours the employer asked for and the employee accepted).</li>
 *   <li>A single task is at most one day's capacity and a multiple of 15 minutes, so every estimate fits somewhere.</li>
 *   <li>Estimates are the employee's. The system does not guess durations; it refuses a plan that cannot be true and shows the totals.</li>
 * </ul>
 */
public final class PlanRules {
    private PlanRules() {}

    public static final int STEP_MINUTES = 15;
    public static final int WORKING_DAYS_PER_WEEK = 5;
    public static final int MAX_TASKS = 500;
    public static final int OPEN_ENDED_DAYS = 366;       // an allocation without an end date can be planned a year ahead

    public record Window(LocalDate first, LocalDate last) {}

    public record Summary(int tasksTotal, int tasksDone, int unscheduled, int overdue, double plannedHours, double doneHours, double spentHours, double extraHours, int percent) {}

    public static int dailyCapacityMinutes(Allocation a) {
        int raw = (int) (a.getHoursPerWeek() * 60.0 / WORKING_DAYS_PER_WEEK) / STEP_MINUTES * STEP_MINUTES;
        return Math.max(STEP_MINUTES, raw);
    }

    public static Window window(Allocation a) { return new Window(a.getStartDate(), a.getEndDate() != null ? a.getEndDate() : a.getStartDate().plusDays(OPEN_ENDED_DAYS)); }

    public static boolean isWorkday(LocalDate d) { return d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY; }

    public static LocalDate nextWorkday(LocalDate d) {
        while (!isWorkday(d)) d = d.plusDays(1);
        return d;
    }

    /** Like Python's {@code :g}: 4.0 -> "4", 2.5 -> "2.5". */
    public static String g(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        String s = String.format(java.util.Locale.ROOT, "%.6g", v);
        if (s.contains(".") && !s.contains("e")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    public static void checkMinutes(Allocation a, int minutes) {
        int cap = dailyCapacityMinutes(a);
        if (minutes > cap) throw ApiException.unprocessable("A task can take at most one working day for this allocation (" + g(cap / 60.0) + " h). Split it into smaller tasks.");
    }

    public static void checkDay(Allocation a, LocalDate day, int minutes, Map<LocalDate, Integer> loads, LocalDate today) {
        Window w = window(a);
        if (day.isBefore(today)) throw ApiException.unprocessable("A plan describes work still to do: choose today or a later day.");
        if (day.isBefore(w.first()) || day.isAfter(w.last())) throw ApiException.unprocessable("Choose a day between " + w.first() + " and " + w.last() + ", the period of this allocation.");
        if (!isWorkday(day)) throw ApiException.unprocessable(day + " is a weekend. Choose a working day (Monday to Friday).");
        int cap = dailyCapacityMinutes(a);
        int used = loads.getOrDefault(day, 0);
        if (used + minutes > cap) {
            throw ApiException.conflict(day + " would hold " + g((used + minutes) / 60.0) + " h, but this allocation allows " + g(cap / 60.0) + " h a day (" + a.getHoursPerWeek()
                + " h a week) and " + g(used / 60.0) + " h are already planned.");
        }
    }

    public static Map<LocalDate, Integer> loadByDay(List<PlanTask> tasks, Long excludeId) {
        Map<LocalDate, Integer> loads = new HashMap<>();
        for (PlanTask t : tasks) if (t.getPlannedDate() != null && !t.getId().equals(excludeId)) loads.merge(t.getPlannedDate(), t.getEstimatedMinutes(), Integer::sum);
        return loads;
    }

    /**
     * Places every unscheduled task on the first working day (in order) that still has room. All or nothing: if the tasks do not fit before
     * the end of the period, nothing is changed and the error says by how much.
     */
    public static int autoSchedule(Allocation a, List<PlanTask> tasks, LocalDate today) {
        List<PlanTask> backlog = new ArrayList<>(tasks.stream().filter(t -> t.getPlannedDate() == null).toList());
        backlog.sort(Comparator.comparingLong(PlanTask::getId));
        if (backlog.isEmpty()) throw ApiException.conflict("There is nothing to schedule: every task already has a day.");
        Window w = window(a);
        int cap = dailyCapacityMinutes(a);
        Map<LocalDate, Integer> loads = loadByDay(tasks, null);
        LocalDate day = nextWorkday(w.first().isAfter(today) ? w.first() : today);
        List<PlanTask> placedTasks = new ArrayList<>();
        List<LocalDate> placedDays = new ArrayList<>();
        List<PlanTask> left = new ArrayList<>();
        for (PlanTask t : backlog) {
            while (!day.isAfter(w.last()) && (!isWorkday(day) || loads.getOrDefault(day, 0) + t.getEstimatedMinutes() > cap)) day = day.plusDays(1);
            if (day.isAfter(w.last())) { left.add(t); continue; }
            loads.merge(day, t.getEstimatedMinutes(), Integer::sum);
            placedTasks.add(t);
            placedDays.add(day);
        }
        if (!left.isEmpty()) {
            int missing = left.stream().mapToInt(PlanTask::getEstimatedMinutes).sum();
            throw ApiException.conflict(left.size() + " task" + (left.size() > 1 ? "s do" : " does") + " not fit before " + w.last() + ": about " + g(missing / 60.0)
                + " h too much for the days that remain. Remove or shrink tasks, or ask the employer for a longer period.");
        }
        for (int i = 0; i < placedTasks.size(); i++) placedTasks.get(i).setPlannedDate(placedDays.get(i));
        return placedTasks.size();
    }

    /** A fingerprint of what the employer approved, so "changed since approval" can be shown honestly. */
    public static String digest(List<PlanTask> tasks) {
        List<PlanTask> sorted = new ArrayList<>(tasks);
        sorted.sort(Comparator.comparingLong(PlanTask::getId));
        StringBuilder sb = new StringBuilder();
        for (PlanTask t : sorted) {
            sb.append(t.getId()).append('|').append(t.getTitle()).append('|').append(t.getDescription()).append('|')
              .append(t.getPlannedDate() == null ? "" : t.getPlannedDate().toString()).append('|').append(t.getEstimatedMinutes()).append('\n');
        }
        return Hashes.sha256(sb.toString());
    }

    /** Extra work is shown beside the plan: it never inflates the progress figures, but its hours count in "spent" and in the timesheet. */
    public static Summary summarise(List<PlanTask> all, LocalDate today) {
        List<PlanTask> extra = all.stream().filter(PlanTask::isExtra).toList();
        List<PlanTask> tasks = all.stream().filter(t -> !t.isExtra()).toList();
        int total = tasks.stream().mapToInt(PlanTask::getEstimatedMinutes).sum();
        List<PlanTask> done = tasks.stream().filter(t -> t.getStatus() == TaskStatus.DONE).toList();
        int doneEstimate = done.stream().mapToInt(PlanTask::getEstimatedMinutes).sum();
        int spent = java.util.stream.Stream.concat(done.stream(), extra.stream()).mapToInt(PlanRules::spentMinutes).sum();
        int extraMinutes = extra.stream().mapToInt(PlanRules::spentMinutes).sum();
        int overdue = (int) tasks.stream().filter(t -> isOverdue(t, today)).count();
        return new Summary(tasks.size(), done.size(), (int) tasks.stream().filter(t -> t.getPlannedDate() == null).count(), overdue, total / 60.0, doneEstimate / 60.0, spent / 60.0,
            extraMinutes / 60.0, total == 0 ? 0 : (int) Math.round(100.0 * doneEstimate / total));
    }

    private static int spentMinutes(PlanTask t) { return t.getActualMinutes() != null && t.getActualMinutes() > 0 ? t.getActualMinutes() : t.getEstimatedMinutes(); }

    public static boolean isOverdue(PlanTask t, LocalDate today) { return t.getStatus() == TaskStatus.TODO && t.getPlannedDate() != null && t.getPlannedDate().isBefore(today); }

    /**
     * A plain, explainable status for the employer. NOT_STARTED: no approved plan yet. DONE: nothing left. ON_TRACK: nothing late.
     * AT_RISK: something is late. LATE: late work is a quarter or more of the planned hours. The thresholds are a judgement, not a model.
     */
    public static String health(List<PlanTask> all, boolean approved, LocalDate today) {
        List<PlanTask> tasks = all.stream().filter(t -> !t.isExtra()).toList();
        if (!approved || tasks.isEmpty()) return "NOT_STARTED";
        if (tasks.stream().allMatch(t -> t.getStatus() == TaskStatus.DONE)) return "DONE";
        List<PlanTask> late = tasks.stream().filter(t -> isOverdue(t, today)).toList();
        if (late.isEmpty()) return "ON_TRACK";
        int total = Math.max(1, tasks.stream().mapToInt(PlanTask::getEstimatedMinutes).sum());
        return late.stream().mapToInt(PlanTask::getEstimatedMinutes).sum() / (double) total >= 0.25 ? "LATE" : "AT_RISK";
    }

    // ----------------------------------------------------------------------------------------------- automatic plan on accept
    /** On time = checked off on or before its planned day. Variance = spent minus estimated, over the estimate, for the tasks that are done (extra work is left out). */
    public static com.intelligentallocator.dto.PlanDtos.PlanCompletion completion(List<PlanTask> all, boolean live, boolean approved) {
        List<PlanTask> tasks = all.stream().filter(t -> !t.isExtra()).toList();
        List<PlanTask> done = tasks.stream().filter(t -> t.getStatus() == TaskStatus.DONE).toList();
        int onTime = 0;
        long estimate = 0, spent = 0;
        for (PlanTask t : done) {
            if (t.getCompletedAt() != null && t.getPlannedDate() != null && !t.getCompletedAt().toLocalDate().isAfter(t.getPlannedDate())) onTime++;
            estimate += t.getEstimatedMinutes();
            spent += spentMinutes(t);
        }
        Summary s = summarise(all, LocalDate.now());
        Integer variance = estimate > 0 ? (int) Math.round((spent - estimate) * 100.0 / estimate) : null;
        // Should and Could tasks may stay open: the plan is ready when everything that matters (the groundwork and the Must work) is checked off
        int optionalOpen = (int) tasks.stream().filter(t -> t.getStatus() != TaskStatus.DONE && isOptional(t)).count();
        int requiredOpen = (int) tasks.stream().filter(t -> t.getStatus() != TaskStatus.DONE && !isOptional(t)).count();
        boolean ready = live && approved && !tasks.isEmpty() && requiredOpen == 0;
        return new com.intelligentallocator.dto.PlanDtos.PlanCompletion(ready, tasks.size(), done.size(), onTime, done.size() - onTime, s.plannedHours(), s.spentHours(), s.extraHours(), variance, optionalOpen);
    }

    /** A Should or Could task from the blueprint; hand-written tasks and the groundwork count as required. */
    public static boolean isOptional(PlanTask t) { return "SHOULD".equals(t.getPriority()) || "COULD".equals(t.getPriority()); }

    public static final double BUFFER = 0.15;                    // a draft plan uses at most 85% of the capacity, so the last days stay free for the unexpected
    public static final int OPEN_ENDED_PLAN_DAYS = 56;           // an allocation with no end date gets a draft for its first eight weeks
    public static final int MIN_STEP_MINUTES = 3 * STEP_MINUTES; // a step shorter than 45 minutes is not worth a line of its own

    /** One step of the project's blueprint, with the hours it needs (per person), ready to be placed on days. */
    public record PlanStep(String title, String description, String phase, double hours, String priority, List<com.intelligentallocator.blueprint.Blueprint.Source> sources) {}
    public record Drafted(String title, String description, String phase, String priority, List<com.intelligentallocator.blueprint.Blueprint.Source> sources, LocalDate plannedDate, int estimatedMinutes) {}
    private record Package(PlanStep step, int minutes) {}

    /** Split {@code total} minutes in proportion to {@code weights}, in whole quarter hours that add up exactly (largest-remainder method). */
    static int[] largestRemainder(int total, double[] weights) {
        int units = total / STEP_MINUTES;
        double sum = 0;
        for (double w : weights) sum += w;
        if (sum == 0) sum = 1.0;
        double[] raw = new double[weights.length];
        int[] parts = new int[weights.length];
        int given = 0;
        for (int i = 0; i < weights.length; i++) { raw[i] = units * weights[i] / sum; parts[i] = (int) raw[i]; given += parts[i]; }
        final double[] rawF = raw;
        final int[] partsF = parts;
        List<Integer> order = new ArrayList<>(IntStream.range(0, weights.length).boxed().toList());
        order.sort((a, b) -> Double.compare(rawF[b] - partsF[b], rawF[a] - partsF[a]));       // stable: ties keep their original order
        int left = units - given;
        for (int k = 0; k < left && k < order.size(); k++) parts[order.get(k)]++;
        for (int i = 0; i < parts.length; i++) parts[i] *= STEP_MINUTES;
        return parts;
    }

    private static int roundToStep(double minutes) { return (int) Math.rint(minutes / STEP_MINUTES) * STEP_MINUTES; }

    /**
     * Place the blueprint's steps on working days. The days run from today (or the start date) to the end date, each holding at most hours/5.
     * Steps keep the blueprint's order (structure, features, build, testing, release, hand-over) and its hours; when the allocation cannot hold them all
     * (at most 85% of its capacity is used, so the final days stay slack) every step is shortened in proportion, and when it holds more than the project
     * needs the tasks are NOT stretched to fill it: the work simply ends early. A step longer than a working day is split into parts, so every task gets
     * a day and each day is its deadline. A window with only a couple of hours gets one honest task instead of ceremony.
     */
    public static List<Drafted> generatePlan(Allocation a, List<PlanStep> steps, LocalDate today) {
        Window w = window(a);
        LocalDate first = w.first(), last = w.last();
        LocalDate floor = first.isAfter(today) ? first : today;
        if (a.getEndDate() == null) {
            LocalDate cap8 = floor.plusDays(OPEN_ENDED_PLAN_DAYS);
            if (cap8.isBefore(last)) last = cap8;
        }
        LocalDate start = nextWorkday(floor);
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(last); d = d.plusDays(1)) if (isWorkday(d)) days.add(d);
        int cap = dailyCapacityMinutes(a);
        if (days.isEmpty()) return List.of();
        int usable = (int) (days.size() * cap * (1 - BUFFER)) / STEP_MINUTES * STEP_MINUTES;
        usable = Math.max(usable, Math.min(cap, STEP_MINUTES * 4));

        List<PlanStep> work = new ArrayList<>(steps);
        // Too much work for the time: take away the least important steps first (Could, then Should; the last in the order first) and never the Must or the groundwork.
        while (work.stream().mapToDouble(x -> x.hours() * 60).sum() > usable) {
            int drop = -1;
            for (int i = 0; i < work.size(); i++) if (Blueprint.rank(work.get(i).priority()) >= 2 && (drop < 0 || Blueprint.rank(work.get(i).priority()) >= Blueprint.rank(work.get(drop).priority()))) drop = i;
            if (drop < 0) break;
            work.remove(drop);
        }
        double neededMinutes = work.stream().mapToDouble(x -> x.hours() * 60).sum();
        int target = neededMinutes <= 0 ? usable : (int) Math.min(usable, Math.round(neededMinutes / STEP_MINUTES) * STEP_MINUTES);

        List<Package> packages = new ArrayList<>();
        if (work.isEmpty() || target < 8 * STEP_MINUTES) {             // under two hours in total: one honest task, no ceremony
            packages.add(new Package(new PlanStep("Deliver the agreed work", "Do the work described in the project brief.", "build", 1, "MUST", List.of()), Math.min(target, usable)));
        } else {
            while (work.size() > 2 && target / (double) work.size() < MIN_STEP_MINUTES) {      // still too many steps for the time: drop the least important, then the lightest; never the first or the last
                int worst = 1;
                for (int i = 1; i < work.size() - 1; i++) {
                    int ri = Blueprint.rank(work.get(i).priority()), rw = Blueprint.rank(work.get(worst).priority());
                    if (ri > rw || (ri == rw && work.get(i).hours() < work.get(worst).hours())) worst = i;
                }
                work.remove(worst);
            }
            int[] shares = largestRemainder(target, work.stream().mapToDouble(x -> Math.max(0.01, x.hours())).toArray());
            for (int i = 0; i < work.size(); i++) packages.add(new Package(work.get(i), shares[i]));
        }

        // Place the packages on the days in order, filling the room left on each day (a step may continue on the next day). A day's room can be wasted by pieces that are
        // too small to be worth a line, so if the last steps do not fit, the whole plan is shortened a little and tried again: the end of the plan is never silently lost.
        List<Drafted> out = new ArrayList<>();
        for (int attempt = 0; attempt < 8; attempt++) {
            out = new ArrayList<>();
            Map<LocalDate, Integer> loads = new HashMap<>();
            int cursor = 0;
            boolean placedAll = true;
            for (Package p : packages) {
                int minutes = attempt == 0 ? p.minutes() : Math.max(STEP_MINUTES, (int) (p.minutes() * Math.pow(0.92, attempt)) / STEP_MINUTES * STEP_MINUTES);
                List<int[]> pieces = new ArrayList<>();                        // {day index, minutes}
                int left = minutes;
                while (left > 0 && cursor < days.size()) {
                    int free = cap - loads.getOrDefault(days.get(cursor), 0);
                    if (free < Math.min(Math.min(left, MIN_STEP_MINUTES), cap)) { cursor++; continue; }
                    int take = Math.min(free, left);
                    pieces.add(new int[] {cursor, take});
                    loads.merge(days.get(cursor), take, Integer::sum);
                    left -= take;
                }
                if (left > 0) placedAll = false;
                for (int n = 0; n < pieces.size(); n++) {
                    String title = pieces.size() == 1 ? p.step().title() : p.step().title() + " (part " + (n + 1) + " of " + pieces.size() + ")";
                    if (title.length() > 200) title = title.substring(0, 200);
                    out.add(new Drafted(title, p.step().description(), p.step().phase(), p.step().priority(), p.step().sources(), days.get(pieces.get(n)[0]), pieces.get(n)[1]));
                }
            }
            if (placedAll) break;
        }
        return out;
    }
}
