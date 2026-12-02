package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The employer sets the week, the planner explains its proposals, the employee turns a goal into days; capacity and ownership are enforced throughout. */
class WeeklyGoalsIT extends AbstractApiIT {
    private record Setup(String employer, String worker, long allocation) {}

    private Setup acceptedAllocation(int hours) {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long workerId = userId(worker);
        setCapacity(workerId, 40);
        Map<String, Object> body = Map.of("title", "Order platform", "description", "A project description that is long enough to pass validation.", "team_size", 1, "hours_per_week", hours,
            "start_date", nextMonday().toString(), "end_date", nextMonday().plusWeeks(4).toString(),
            "requirements", List.of(Map.of("label", "Docker", "importance", "MUST", "min_level", 4), Map.of("label", "Kubernetes", "importance", "MUST", "min_level", 3), Map.of("label", "SQL", "importance", "NICE", "min_level", 2)));
        Resp problem = post("/api/problems", employer, body);
        assertThat(problem.status()).as(String.valueOf(problem.body())).isEqualTo(201);
        Resp allocation = allocate(employer, problem.body().get("id").asLong(), workerId, hours);
        assertThat(allocation.status()).as(String.valueOf(allocation.body())).isEqualTo(201);
        long id = allocation.body().get("id").asLong();
        assertThat(post("/api/me/allocations/" + id + "/respond", worker, Map.of("accept", true)).status()).isEqualTo(200);
        // accepting drafts a plan on its own (see AllocationFlowIT); these tests are about weekly goals and daily tasks, so they start from an empty plan
        jdbc.update("delete from plan_tasks where allocation_id = ?", id);
        return new Setup(employer, worker, id);
    }

    private Resp goal(Setup s, LocalDate week, String title, double hours) {
        return post("/api/allocations/" + s.allocation() + "/weeks/goals", s.employer(), Map.of("week_start", week.toString(), "title", title, "target_hours", hours));
    }

    @Test
    void theEmployerSetsGoalsWithinTheAgreedHoursAndTheEmployeeSeesThem() {
        Setup s = acceptedAllocation(20);
        LocalDate week = nextMonday();
        assertThat(goal(s, week, "Ship the order API", 12).status()).isEqualTo(201);
        assertThat(goal(s, week, "Write the runbook", 8).status()).isEqualTo(201);
        Resp tooMuch = goal(s, week, "One more thing", 1);
        assertThat(tooMuch.status()).as("20 h a week are already assigned").isEqualTo(409);
        assertThat(tooMuch.body().get("detail").asText()).contains("20 h a week");

        JsonNode seen = get("/api/allocations/" + s.allocation() + "/weeks", s.worker()).body();
        assertThat(seen.get("can_set").asBoolean()).isFalse();
        JsonNode first = seen.get("weeks").get(0);
        assertThat(first.get("assigned_hours").asDouble()).isEqualTo(20.0);
        assertThat(first.get("goals").size()).isEqualTo(2);
        assertThat(get("/api/allocations/" + s.allocation() + "/weeks", s.employer()).body().get("can_set").asBoolean()).isTrue();
    }

    @Test
    void badGoalsAreRefusedWithAReason() {
        Setup s = acceptedAllocation(20);
        assertThat(goal(s, nextMonday().plusDays(1), "Not a Monday", 4).status()).isEqualTo(422);
        assertThat(goal(s, nextMonday().plusWeeks(9), "Outside the period", 4).status()).isEqualTo(422);
        assertThat(goal(s, nextMonday(), "Zero", 0).status()).isEqualTo(422);
        assertThat(goal(s, nextMonday(), "Odd quarter", 1.1).status()).isEqualTo(422);
        assertThat(post("/api/allocations/" + s.allocation() + "/weeks/goals", s.employer(),
            Map.of("week_start", nextMonday().toString(), "title", "Bad requirement", "target_hours", 2, "requirement_id", 999999999)).status()).isEqualTo(422);
    }

    @Test
    void onlyTheEmployerSetsGoalsAndOnlyThePartiesSeeThem() {
        Setup s = acceptedAllocation(20);
        String other = register(email("emp2"), "EMPLOYER").get("access_token").asText();
        String stranger = register(email("stranger"), "EMPLOYEE").get("access_token").asText();
        assertThat(post("/api/allocations/" + s.allocation() + "/weeks/goals", s.worker(), Map.of("week_start", nextMonday().toString(), "title", "Self-assigned", "target_hours", 2)).status()).isEqualTo(403);
        assertThat(post("/api/allocations/" + s.allocation() + "/weeks/goals", other, Map.of("week_start", nextMonday().toString(), "title", "Not mine", "target_hours", 2)).status()).isIn(403, 404);
        assertThat(get("/api/allocations/" + s.allocation() + "/weeks", other).status()).isEqualTo(404);
        assertThat(get("/api/allocations/" + s.allocation() + "/weeks", stranger).status()).isEqualTo(404);
        assertThat(post("/api/allocations/" + s.allocation() + "/weeks/propose", s.worker(), null).status()).isEqualTo(403);
        assertThat(post("/api/allocations/" + s.allocation() + "/weeks/propose-tasks", s.employer(), null).status()).isEqualTo(403);
    }

    @Test
    void theWeekProposalSharesTheHoursByScoreAndExplainsEveryNumber() {
        Setup s = acceptedAllocation(20);
        Resp r = post("/api/allocations/" + s.allocation() + "/weeks/propose?week=" + nextMonday(), s.employer(), null);
        assertThat(r.status()).as(String.valueOf(r.body())).isEqualTo(200);
        JsonNode goals = r.body().get("goals");
        assertThat(goals.size()).isGreaterThanOrEqualTo(2);
        double total = 0;
        for (JsonNode g : goals) {
            total += g.get("target_hours").asDouble();
            assertThat(g.get("rationale").asText()).contains("score").contains("gap").contains("h");
        }
        assertThat(total).as("never more than the agreed hours").isLessThanOrEqualTo(20.0);
        assertThat(r.body().get("flow").asText()).contains("Order of work");
        assertThat(r.body().get("learned").get("weights_evidence").asText()).as("no history yet: says so").contains("Starting value");
    }

    @Test
    void theEmployeeGetsDailyTasksForAGoalAndLinksThemToIt() {
        Setup s = acceptedAllocation(20);
        long goalId = goal(s, nextMonday(), "Ship the order API", 10).body().get("id").asLong();
        Resp proposal = post("/api/allocations/" + s.allocation() + "/weeks/propose-tasks?week=" + nextMonday(), s.worker(), null);
        assertThat(proposal.status()).as(String.valueOf(proposal.body())).isEqualTo(200);
        JsonNode tasks = proposal.body().get("tasks");
        assertThat(tasks.size()).isGreaterThanOrEqualTo(1);
        for (JsonNode t : tasks) {
            assertThat(t.get("weekly_goal_id").asLong()).isEqualTo(goalId);
            assertThat(t.get("rationale").asText()).isNotBlank();
            Resp added = post("/api/allocations/" + s.allocation() + "/plan/tasks", s.worker(), Map.of("title", t.get("title").asText(), "estimated_hours", t.get("estimated_hours").asDouble(),
                "planned_date", t.get("planned_date").asText(), "weekly_goal_id", goalId, "rationale", t.get("rationale").asText()));
            assertThat(added.status()).as(String.valueOf(added.body())).isEqualTo(201);
        }
        JsonNode week = get("/api/allocations/" + s.allocation() + "/weeks", s.worker()).body().get("weeks").get(0);
        assertThat(week.get("goals").get(0).get("task_count").asInt()).isEqualTo(tasks.size());
        assertThat(week.get("goals").get(0).get("status").asText()).isEqualTo("IN_PROGRESS");
        // proposing again does not pile more tasks on a goal that is already covered
        JsonNode again = post("/api/allocations/" + s.allocation() + "/weeks/propose-tasks?week=" + nextMonday(), s.worker(), null).body();
        assertThat(again.get("tasks").size()).isZero();
    }

    @Test
    void aTaskCannotBeLinkedToAnotherAllocationsGoalOrAnotherWeek() {
        Setup a = acceptedAllocation(20);
        Setup b = acceptedAllocation(20);
        long foreign = goal(b, nextMonday(), "Theirs", 4).body().get("id").asLong();
        Resp wrongAllocation = post("/api/allocations/" + a.allocation() + "/plan/tasks", a.worker(), Map.of("title", "Sneaky task", "estimated_hours", 1, "weekly_goal_id", foreign));
        assertThat(wrongAllocation.status()).isEqualTo(422);
        long mine = goal(a, nextMonday(), "Mine", 4).body().get("id").asLong();
        Resp wrongWeek = post("/api/allocations/" + a.allocation() + "/plan/tasks", a.worker(),
            Map.of("title", "Next week task", "estimated_hours", 1, "planned_date", nextMonday().plusWeeks(1).toString(), "weekly_goal_id", mine));
        assertThat(wrongWeek.status()).isEqualTo(422);
    }

    @Test
    void aGoalWithCheckedOffWorkCannotBeRemoved() {
        Setup s = acceptedAllocation(20);
        long goalId = goal(s, nextMonday(), "Ship it", 4).body().get("id").asLong();
        long task = post("/api/allocations/" + s.allocation() + "/plan/tasks", s.worker(), Map.of("title", "Build it", "estimated_hours", 2, "planned_date", nextMonday().toString(), "weekly_goal_id", goalId))
            .body().get("tasks").get(0).get("id").asLong();
        jdbc.update("update plan_tasks set status = 'DONE', actual_minutes = 120, completed_at = now(6) where id = ?", task);
        assertThat(call("DELETE", "/api/allocations/" + s.allocation() + "/weeks/goals/" + goalId, s.employer(), null).status()).isEqualTo(409);
        long empty = goal(s, nextMonday(), "Never started", 2).body().get("id").asLong();
        assertThat(call("DELETE", "/api/allocations/" + s.allocation() + "/weeks/goals/" + empty, s.employer(), null).status()).isEqualTo(200);
    }

    @Test
    void changingAPlannerGoalByHandMakesItTheEmployersOwnEvidence() {
        Setup s = acceptedAllocation(20);
        Resp created = post("/api/allocations/" + s.allocation() + "/weeks/goals", s.employer(),
            Map.of("week_start", nextMonday().toString(), "title", "From the planner", "target_hours", 6, "source", "PLANNER", "rationale", "because"));
        assertThat(created.status()).isEqualTo(201);
        long id = created.body().get("id").asLong();
        assertThat(created.body().get("source").asText()).isEqualTo("PLANNER");
        Resp edited = call("PATCH", "/api/allocations/" + s.allocation() + "/weeks/goals/" + id, s.employer(), Map.of("target_hours", 8));
        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.body().get("source").asText()).isEqualTo("EMPLOYER");
        assertThat(call("PATCH", "/api/allocations/" + s.allocation() + "/weeks/goals/" + id, s.employer(), Map.of("target_hours", 30)).status()).as("over the agreed hours").isEqualTo(409);
        assertThat(call("PATCH", "/api/allocations/" + s.allocation() + "/weeks/goals/" + id, s.employer(), Map.of()).status()).isEqualTo(422);
    }
}
