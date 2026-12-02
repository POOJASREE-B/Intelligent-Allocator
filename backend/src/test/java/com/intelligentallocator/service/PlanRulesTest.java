package com.intelligentallocator.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.PlanTask;
import com.intelligentallocator.domain.TaskStatus;
import com.intelligentallocator.exception.ApiException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlanRulesTest {
    // 2026-11-16 is a Monday
    private static final LocalDate MON = LocalDate.of(2026, 11, 16);

    private static Allocation allocation(int hoursPerWeek, LocalDate start, LocalDate end) {
        Allocation a = new Allocation();
        a.setHoursPerWeek(hoursPerWeek);
        a.setStartDate(start);
        a.setEndDate(end);
        return a;
    }

    private static PlanTask task(long id, int minutes, LocalDate day, TaskStatus status) {
        PlanTask t = new PlanTask();
        t.setId(id);
        t.setTitle("task " + id);
        t.setDescription("");
        t.setEstimatedMinutes(minutes);
        t.setPlannedDate(day);
        t.setStatus(status);
        return t;
    }

    @Test
    void dailyCapacityIsWeeklyHoursOverFiveInQuarterHours() {
        assertEquals(240, PlanRules.dailyCapacityMinutes(allocation(20, MON, null)));
        assertEquals(120, PlanRules.dailyCapacityMinutes(allocation(10, MON, null)));
        assertEquals(15, PlanRules.dailyCapacityMinutes(allocation(1, MON, null)));        // never below one step
        assertEquals(105, PlanRules.dailyCapacityMinutes(allocation(9, MON, null)));       // 108 min rounded down to 105
    }

    @Test
    void openEndedAllocationCanBePlannedAYearAhead() {
        PlanRules.Window w = PlanRules.window(allocation(20, MON, null));
        assertEquals(MON, w.first());
        assertEquals(MON.plusDays(366), w.last());
    }

    @Test
    void aTaskLongerThanOneDayIsRefused() {
        Allocation a = allocation(20, MON, null);
        PlanRules.checkMinutes(a, 240);
        ApiException e = assertThrows(ApiException.class, () -> PlanRules.checkMinutes(a, 255));
        assertEquals(422, e.getStatus().value());
    }

    @Test
    void aDayCannotBeOverbooked() {
        Allocation a = allocation(20, MON, MON.plusDays(30));
        Map<LocalDate, Integer> loads = Map.of(MON, 180);
        PlanRules.checkDay(a, MON, 60, loads, MON);                                          // exactly full is fine
        ApiException e = assertThrows(ApiException.class, () -> PlanRules.checkDay(a, MON, 75, loads, MON));
        assertEquals(409, e.getStatus().value());
    }

    @Test
    void weekendsPastDaysAndDaysOutsideThePeriodAreRefused() {
        Allocation a = allocation(20, MON, MON.plusDays(10));
        assertEquals(422, assertThrows(ApiException.class, () -> PlanRules.checkDay(a, MON.plusDays(5), 60, Map.of(), MON)).getStatus().value());   // Saturday
        assertEquals(422, assertThrows(ApiException.class, () -> PlanRules.checkDay(a, MON.minusDays(1), 60, Map.of(), MON)).getStatus().value());   // before today
        assertEquals(422, assertThrows(ApiException.class, () -> PlanRules.checkDay(a, MON.plusDays(14), 60, Map.of(), MON)).getStatus().value());  // after the end
    }

    @Test
    void autoScheduleFillsDaysInOrderAndSkipsTheWeekend() {
        Allocation a = allocation(20, LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 27));   // starts on a Friday
        List<PlanTask> tasks = List.of(task(1, 240, null, TaskStatus.TODO), task(2, 240, null, TaskStatus.TODO), task(3, 120, null, TaskStatus.TODO));
        assertEquals(3, PlanRules.autoSchedule(a, tasks, LocalDate.of(2026, 11, 18)));
        assertEquals(LocalDate.of(2026, 11, 20), tasks.get(0).getPlannedDate());
        assertEquals(LocalDate.of(2026, 11, 23), tasks.get(1).getPlannedDate());                  // Monday
        assertEquals(LocalDate.of(2026, 11, 24), tasks.get(2).getPlannedDate());
    }

    @Test
    void autoScheduleIsAllOrNothing() {
        Allocation a = allocation(20, MON, MON);                                                  // a single day of 4 hours
        List<PlanTask> tasks = List.of(task(1, 120, null, TaskStatus.TODO), task(2, 120, null, TaskStatus.TODO), task(3, 120, null, TaskStatus.TODO));
        ApiException e = assertThrows(ApiException.class, () -> PlanRules.autoSchedule(a, tasks, MON));
        assertEquals(409, e.getStatus().value());
        tasks.forEach(t -> assertNull(t.getPlannedDate()));                                       // nothing was changed
    }

    @Test
    void digestChangesWhenWhatWasApprovedChanges() {
        List<PlanTask> before = List.of(task(1, 60, MON, TaskStatus.TODO), task(2, 60, MON.plusDays(1), TaskStatus.TODO));
        String d = PlanRules.digest(before);
        assertEquals(d, PlanRules.digest(List.of(before.get(1), before.get(0))));                 // order does not matter
        assertNotEquals(d, PlanRules.digest(List.of(task(1, 75, MON, TaskStatus.TODO), before.get(1))));
        assertNotEquals(d, PlanRules.digest(List.of(task(1, 60, MON.plusDays(2), TaskStatus.TODO), before.get(1))));
        assertEquals(64, d.length());
    }

    @Test
    void healthIsPlainAndExplainable() {
        LocalDate today = MON.plusDays(2);
        List<PlanTask> onTrack = List.of(task(1, 60, today, TaskStatus.TODO), task(2, 60, today.plusDays(1), TaskStatus.TODO));
        assertEquals("NOT_STARTED", PlanRules.health(onTrack, false, today));
        assertEquals("NOT_STARTED", PlanRules.health(List.of(), true, today));
        assertEquals("ON_TRACK", PlanRules.health(onTrack, true, today));
        assertEquals("DONE", PlanRules.health(List.of(task(1, 60, MON, TaskStatus.DONE)), true, today));
        // 1 of 8 hours late = 12.5%: at risk
        assertEquals("AT_RISK", PlanRules.health(List.of(task(1, 60, MON, TaskStatus.TODO), task(2, 420, today, TaskStatus.TODO)), true, today));
        // 2 of 8 hours late = 25%: late
        assertEquals("LATE", PlanRules.health(List.of(task(1, 120, MON, TaskStatus.TODO), task(2, 360, today, TaskStatus.TODO)), true, today));
    }

    @Test
    void summaryCountsHoursAndProgress() {
        List<PlanTask> tasks = List.of(task(1, 60, MON, TaskStatus.DONE), task(2, 180, MON.plusDays(1), TaskStatus.TODO), task(3, 60, null, TaskStatus.TODO));
        tasks.get(0).setActualMinutes(90);
        PlanRules.Summary s = PlanRules.summarise(tasks, MON.plusDays(3));
        assertEquals(3, s.tasksTotal());
        assertEquals(1, s.tasksDone());
        assertEquals(1, s.unscheduled());
        assertEquals(1, s.overdue());
        assertEquals(5.0, s.plannedHours(), 1e-9);
        assertEquals(1.0, s.doneHours(), 1e-9);
        assertEquals(1.5, s.spentHours(), 1e-9);
        assertEquals(20, s.percent());
        assertFalse(PlanRules.isOverdue(tasks.get(0), MON.plusDays(3)));
        assertTrue(PlanRules.isOverdue(tasks.get(1), MON.plusDays(3)));
    }

    @Test
    void hoursAreFormattedLikePythonsG() {
        assertEquals("4", PlanRules.g(4.0));
        assertEquals("2.5", PlanRules.g(2.5));
        assertEquals("0.25", PlanRules.g(0.25));
    }

    // ---------------------------------------------------------------------------------------- the plan drafted when an allocation is accepted
    private static List<PlanRules.PlanStep> steps() {
        return List.of(
            new PlanRules.PlanStep("Set up the project", "d", "structure", 10, "ESSENTIAL", List.of()),
            new PlanRules.PlanStep("Plan the features", "d", "features", 8, "ESSENTIAL", List.of()),
            new PlanRules.PlanStep("Build feature 1", "d", "build", 30, "MUST", List.of()),
            new PlanRules.PlanStep("Build feature 2", "d", "build", 20, "COULD", List.of()),
            new PlanRules.PlanStep("Test and review", "d", "quality", 15, "ESSENTIAL", List.of()),
            new PlanRules.PlanStep("Hand over", "d", "handover", 5, "ESSENTIAL", List.of()));
    }

    @Test
    void aDraftPlanKeepsEveryTaskInsideTheDayLimitTheWindowAndTheWeekdays() {
        Allocation a = allocation(20, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 12, 18));
        var plan = PlanRules.generatePlan(a, steps(), LocalDate.of(2026, 11, 20));
        int cap = PlanRules.dailyCapacityMinutes(a);
        Map<LocalDate, Integer> load = new java.util.HashMap<>();
        for (var d : plan) {
            load.merge(d.plannedDate(), d.estimatedMinutes(), Integer::sum);
            assertTrue(d.plannedDate().getDayOfWeek().getValue() <= 5, "weekday");
            assertFalse(d.plannedDate().isBefore(a.getStartDate()) || d.plannedDate().isAfter(a.getEndDate()), "inside the allocation");
            assertEquals(0, d.estimatedMinutes() % 15, "quarter hours");
        }
        assertTrue(load.values().stream().allMatch(v -> v <= cap), "no day over " + cap);
    }

    @Test
    void theStepsKeepTheirOrderAndTheirPhases() {
        Allocation a = allocation(20, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 12, 18));
        var plan = PlanRules.generatePlan(a, steps(), LocalDate.of(2026, 11, 20));
        assertTrue(plan.get(0).title().startsWith("Set up the project"));
        assertTrue(plan.get(plan.size() - 1).title().startsWith("Hand over"));
        assertEquals("structure", plan.get(0).phase());
        for (int i = 1; i < plan.size(); i++) assertFalse(plan.get(i).plannedDate().isBefore(plan.get(i - 1).plannedDate()), "dates never go backwards");
    }

    @Test
    void aProjectThatFitsIsNotStretchedToFillTheAllocation() {
        // 88 h of work in a 4-week, 20 h a week allocation (68 h usable at 85%): compressed; in a 12-week one (204 h usable): the work ends early
        var tasks = steps();
        Allocation shortWindow = allocation(20, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 12, 18));
        Allocation longWindow = allocation(20, LocalDate.of(2026, 11, 23), LocalDate.of(2027, 2, 12));
        int compressed = PlanRules.generatePlan(shortWindow, tasks, LocalDate.of(2026, 11, 20)).stream().mapToInt(PlanRules.Drafted::estimatedMinutes).sum();
        int relaxed = PlanRules.generatePlan(longWindow, tasks, LocalDate.of(2026, 11, 20)).stream().mapToInt(PlanRules.Drafted::estimatedMinutes).sum();
        assertEquals(88 * 60, relaxed, "all the hours the project needs, no more");
        assertTrue(compressed < 88 * 60 && compressed <= 20 * 60 / 5 * 20 * 0.85 + 15, "shortened to fit 85% of the capacity");
    }

    @Test
    void aWeekendStartOpenEndedAllocationStartsOnAMondayAndIsPlannedForEightWeeks() {
        LocalDate saturday = LocalDate.of(2026, 11, 21);
        var plan = PlanRules.generatePlan(allocation(2, saturday, null), steps(), saturday);
        assertFalse(plan.isEmpty());
        assertEquals(LocalDate.of(2026, 11, 23), plan.get(0).plannedDate());
        assertTrue(plan.stream().noneMatch(d -> d.plannedDate().isAfter(saturday.plusDays(PlanRules.OPEN_ENDED_PLAN_DAYS))));
    }

    @Test
    void aWindowWithNoWorkingDayGivesNoPlanAndATinyOneGivesAnHonestHandfulOfTasks() {
        LocalDate saturday = LocalDate.of(2026, 11, 21);
        assertTrue(PlanRules.generatePlan(allocation(10, saturday, saturday.plusDays(1)), steps(), saturday).isEmpty());
        Allocation tiny = allocation(5, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 24));
        var plan = PlanRules.generatePlan(tiny, steps(), LocalDate.of(2026, 11, 23));
        assertTrue(plan.stream().allMatch(d -> d.title().startsWith("Deliver the agreed work")), "no ceremony in a two-day, one-hour-a-day job");
        assertTrue(plan.stream().mapToInt(PlanRules.Drafted::estimatedMinutes).sum() <= 2 * PlanRules.dailyCapacityMinutes(tiny));
    }

    @Test
    void whenThereIsTooLittleTimeTheLightestMiddleStepsAreDroppedAndTheEndsStay() {
        Allocation a = allocation(10, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 27));       // one week, 10 h a week: 8.5 h usable
        var plan = PlanRules.generatePlan(a, steps(), LocalDate.of(2026, 11, 23));
        assertTrue(plan.get(0).title().startsWith("Set up the project"));
        assertTrue(plan.get(plan.size() - 1).title().startsWith("Hand over"));
        assertTrue(plan.stream().mapToInt(PlanRules.Drafted::estimatedMinutes).allMatch(m -> m >= 15));
    }

    @Test
    void theSplitIsInQuarterHoursThatAddUpExactly() {
        int[] parts = PlanRules.largestRemainder(600, new double[] {1.0, 1.0, 0.4});
        assertEquals(600, java.util.Arrays.stream(parts).sum());
        assertTrue(java.util.Arrays.stream(parts).allMatch(x -> x % 15 == 0));
    }

    @Test
    void whenTimeIsShortTheCouldWorkGoesFirstAndTheMustWorkKeepsAllItsHours() {
        // 21 working days at 4 h: room for 71 h of the 88 h; the 20 h Could feature is the one left out
        Allocation a = allocation(20, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 12, 21));
        var plan = PlanRules.generatePlan(a, steps(), LocalDate.of(2026, 11, 23));
        assertTrue(plan.stream().noneMatch(d -> d.title().startsWith("Build feature 2")), "the Could feature is dropped");
        assertEquals(30 * 60, plan.stream().filter(d -> d.title().startsWith("Build feature 1")).mapToInt(PlanRules.Drafted::estimatedMinutes).sum(), "the Must feature keeps all 30 h");
        assertTrue(plan.stream().anyMatch(d -> d.title().startsWith("Hand over")), "the end of the plan is never lost");
        assertEquals("MUST", plan.stream().filter(d -> d.title().startsWith("Build feature 1")).findFirst().orElseThrow().priority());
    }

    @Test
    void theEndOfThePlanIsNeverLostToFragmentedDays() {
        for (int hours : new int[] {5, 10, 12, 25, 40}) {
            for (int weeks : new int[] {1, 2, 3, 6}) {
                Allocation a = allocation(hours, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 23).plusWeeks(weeks).minusDays(3));
                var plan = PlanRules.generatePlan(a, steps(), LocalDate.of(2026, 11, 23));
                if (plan.isEmpty()) continue;
                String last = plan.get(plan.size() - 1).title();
                assertTrue(last.startsWith("Hand over") || last.startsWith("Deliver the agreed work"), hours + " h x " + weeks + " weeks ended with " + last);
            }
        }
    }
}
