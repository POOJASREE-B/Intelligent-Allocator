package com.intelligentallocator.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.intelligentallocator.service.WeekPlanner.Calibration;
import com.intelligentallocator.service.WeekPlanner.Observed;
import com.intelligentallocator.service.WeekPlanner.Req;
import com.intelligentallocator.service.WeekPlanner.Room;
import com.intelligentallocator.service.WeekPlanner.Weights;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeekPlannerTest {
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);
    private static final Calibration NEUTRAL = WeekPlanner.calibrate(List.of(), List.of());
    private static final Weights PRIOR = WeekPlanner.learnWeights(List.of());

    @Test
    void withoutHistoryTheStartingValuesAreUsedAndSaid() {
        assertThat(NEUTRAL.factor()).isEqualTo(1.0);
        assertThat(NEUTRAL.evidence()).contains("No finished tasks");
        assertThat(PRIOR.mustOverNice()).isEqualTo(3.0);
        assertThat(PRIOR.evidence()).contains("Starting value");
    }

    @Test
    void aPersonWhoRunsOverTheirEstimatesGetsLessWorkPerGoalAndTheNumberComesFromTheirTasks() {
        List<double[]> own = new ArrayList<>();
        for (int i = 0; i < 20; i++) own.add(new double[] {60, 90});         // every task took 1.5x
        Calibration c = WeekPlanner.calibrate(own, List.of());
        assertThat(c.factor()).isBetween(1.3, 1.5);                           // 20 tasks outweigh the 5 imaginary ones that pull towards 1.0
        assertThat(c.evidence()).contains("20 finished tasks");
        assertThat(WeekPlanner.calibrate(own.subList(0, 1), List.of()).factor()).as("one task barely moves it").isLessThan(1.1);
    }

    @Test
    void theFactorStaysWithinSaneBounds() {
        List<double[]> wild = new ArrayList<>();
        for (int i = 0; i < 200; i++) wild.add(new double[] {15, 480});
        assertThat(WeekPlanner.calibrate(wild, wild).factor()).isEqualTo(3.0);
    }

    @Test
    void mustWeightIsLearnedFromGoalsTheEmployerSetByHand() {
        Weights w = WeekPlanner.learnWeights(List.of(new Observed("MUST", 900, 40), new Observed("NICE", 150, 40)));
        assertThat(w.mustOverNice()).as("observed 6x pulls the 3x starting value up").isGreaterThan(4.5).isLessThan(6.0);
        assertThat(w.evidence()).contains("Learned from 80 goals");
    }

    @Test
    void theWeekIsSharedByScoreNeverExceedsTheHoursAndEveryGoalGetsAtLeastAnHour() {
        List<Req> reqs = List.of(new Req(1, "Docker", "MUST", 4, 2, 0), new Req(2, "Kubernetes", "MUST", 3, 0, 0), new Req(3, "SQL", "NICE", 3, 3, 0), new Req(4, "Python", "MUST", 3, 4, 0));
        var p = WeekPlanner.proposeWeek(MONDAY, 20 * 60, 20 * 60, "Order platform", reqs, PRIOR, NEUTRAL);
        assertThat(p.goals().stream().mapToInt(WeekPlanner.GoalProposal::targetMinutes).sum()).isEqualTo(20 * 60);
        assertThat(p.goals().get(0).requirement()).as("the biggest gap goes first").isEqualTo("Kubernetes");
        assertThat(p.goals()).allSatisfy(g -> assertThat(g.targetMinutes()).isGreaterThanOrEqualTo(WeekPlanner.MIN_GOAL_MINUTES));
        assertThat(p.goals().get(0).rationale()).contains("score").contains("gap of 3").contains("50%");
        assertThat(p.leftForLater()).anyMatch(x -> x.startsWith("SQL"));
    }

    @Test
    void workAlreadyInvestedLowersAScoreSoTheNextWeekMovesOn() {
        Req fresh = new Req(1, "Docker", "MUST", 4, 2, 0), worked = new Req(1, "Docker", "MUST", 4, 2, 20 * 60), other = new Req(2, "Kubernetes", "MUST", 4, 2, 0);
        assertThat(WeekPlanner.proposeWeek(MONDAY, 600, 1200, "P", List.of(fresh, other), PRIOR, NEUTRAL).goals().get(0).requirementId()).isEqualTo(1L);
        assertThat(WeekPlanner.proposeWeek(MONDAY, 600, 1200, "P", List.of(worked, other), PRIOR, NEUTRAL).goals().get(0).requirementId()).isEqualTo(2L);
    }

    @Test
    void tooLittleTimeOrNoRequirementsGivesNoGoalsAndAReason() {
        assertThat(WeekPlanner.proposeWeek(MONDAY, 30, 1200, "P", List.of(new Req(1, "A", "MUST", 3, 0, 0)), PRIOR, NEUTRAL).flow()).contains("too little");
        assertThat(WeekPlanner.proposeWeek(MONDAY, 1200, 1200, "P", List.of(), PRIOR, NEUTRAL).flow()).contains("no requirements");
    }

    @Test
    void daysStudyBeforePracticeFitTheFreeRoomAndSayWhatDidNotFit() {
        List<Room> rooms = List.of(new Room(MONDAY, 240), new Room(MONDAY.plusDays(1), 240), new Room(MONDAY.plusDays(2), 120));
        var plan = WeekPlanner.proposeDays("Docker", "Order platform", 600, 2, 2, 4, rooms, NEUTRAL, 0);
        assertThat(plan.tasks().get(0).title()).startsWith("Study Docker");
        assertThat(plan.tasks().get(plan.tasks().size() - 1).title()).startsWith("Apply Docker");
        assertThat(plan.tasks().stream().mapToInt(WeekPlanner.TaskProposal::minutes).sum()).isEqualTo(600);
        for (Room room : rooms) assertThat(plan.tasks().stream().filter(t -> t.date().equals(room.date())).mapToInt(WeekPlanner.TaskProposal::minutes).sum()).isLessThanOrEqualTo(room.freeMinutes());
        assertThat(plan.tasks()).allSatisfy(t -> { assertThat(t.minutes() % 15).isZero(); assertThat(t.rationale()).isNotBlank(); });

        var tight = WeekPlanner.proposeDays("Docker", "P", 600, 0, 4, 4, List.of(new Room(MONDAY, 120)), NEUTRAL, 0);
        assertThat(tight.unplacedMinutes()).isEqualTo(480);
        assertThat(tight.note()).contains("did not fit");
        assertThat(tight.tasks()).allSatisfy(t -> assertThat(t.title()).startsWith("Apply"));
    }

    @Test
    void aSlowerPersonGetsFewerEstimateHoursForTheSameGoal() {
        List<double[]> slow = new ArrayList<>();
        for (int i = 0; i < 30; i++) slow.add(new double[] {60, 120});
        var rooms = List.of(new Room(MONDAY, 480), new Room(MONDAY.plusDays(1), 480));
        int normal = WeekPlanner.proposeDays("X", "P", 600, 0, 3, 3, rooms, NEUTRAL, 0).estimateMinutes();
        int slower = WeekPlanner.proposeDays("X", "P", 600, 0, 3, 3, rooms, WeekPlanner.calibrate(slow, slow), 0).estimateMinutes();
        assertThat(slower).isLessThan(normal);
    }
}
