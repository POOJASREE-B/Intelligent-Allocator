package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A plan has a lifecycle that ends, and a trail that records it: who did what, when, from which status to which. */
class PlanLifecycleIT extends AbstractApiIT {
    private record Setup(String employer, String employee, long allocationId) {}

    private Setup accepted() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employee);
        setCapacity(employeeId, 40);
        long id = allocate(employer, createProblem(employer, "Lifecycle", 20), employeeId, 20).body().get("id").asLong();
        assertThat(post("/api/me/allocations/" + id + "/respond", employee, Map.of("accept", true)).status()).isEqualTo(200);
        return new Setup(employer, employee, id);
    }

    private List<String> events(Setup s, String token) {
        List<String> out = new ArrayList<>();
        for (JsonNode e : get("/api/allocations/" + s.allocationId() + "/plan/history", token).body()) out.add(e.get("event").asText());
        return out;
    }

    @Test
    void theTrailRecordsDraftingEditsAndExtraWorkInOrderForBothSides() {
        Setup s = accepted();
        assertThat(events(s, s.employee())).containsExactly("auto_generated");
        JsonNode plan = get("/api/allocations/" + s.allocationId() + "/plan", s.employer()).body();
        long first = plan.get("tasks").get(0).get("id").asLong();
        assertThat(call("PATCH", "/api/allocations/" + s.allocationId() + "/plan/tasks/" + first, s.employer(), Map.of("title", "Kick-off call")).status()).isEqualTo(200);
        jdbc.update("update allocations set start_date = ? where id = ?", java.time.LocalDate.now().minusDays(7), s.allocationId());
        assertThat(post("/api/allocations/" + s.allocationId() + "/plan/extra", s.employee(), Map.of("title", "Hotfix", "hours_spent", 1.5)).status()).isEqualTo(201);
        assertThat(events(s, s.employer())).containsExactly("auto_generated", "employer_edit", "extra_work");
        JsonNode last = get("/api/allocations/" + s.allocationId() + "/plan/history", s.employee()).body().get(2);
        assertThat(last.get("actor_role").asText()).isEqualTo("EMPLOYEE");
        assertThat(last.get("from_status").asText()).isEqualTo("APPROVED");
        assertThat(last.get("to_status").asText()).isEqualTo("APPROVED");
    }

    @Test
    void anOutsiderCannotReadTheTrail() {
        Setup s = accepted();
        String stranger = register(email("emp"), "EMPLOYER").get("access_token").asText();
        assertThat(get("/api/allocations/" + s.allocationId() + "/plan/history", stranger).status()).isIn(403, 404);
        String otherEmployee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        assertThat(get("/api/allocations/" + s.allocationId() + "/plan/history", otherEmployee).status()).isIn(403, 404);
    }

    @Test
    void completingTheProjectClosesThePlanAndFreezesIt() {
        Setup s = accepted();
        // the plan still has open tasks: completing needs the employer's confirmation
        assertThat(post("/api/allocations/" + s.allocationId() + "/complete", s.employer(), null).status()).isEqualTo(409);
        Resp done = post("/api/allocations/" + s.allocationId() + "/complete?force=true", s.employer(), null);
        assertThat(done.status()).as(String.valueOf(done.body())).isEqualTo(200);

        JsonNode plan = get("/api/allocations/" + s.allocationId() + "/plan", s.employee()).body();
        assertThat(plan.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(plan.get("closed_at").isNull()).isFalse();
        assertThat(plan.get("can_edit").asBoolean()).isFalse();
        assertThat(plan.get("can_add_extra").asBoolean()).isFalse();
        assertThat(plan.get("completion").get("tasks_done").asInt()).isLessThan(plan.get("completion").get("tasks_total").asInt());
        assertThat(post("/api/allocations/" + s.allocationId() + "/plan/tasks", s.employer(), Map.of("title", "Too late", "estimated_hours", 1)).status()).isEqualTo(409);
        assertThat(post("/api/allocations/" + s.allocationId() + "/plan/extra", s.employee(), Map.of("title", "Too late", "hours_spent", 1)).status()).isEqualTo(409);
        List<String> trail = events(s, s.employer());
        assertThat(trail.get(trail.size() - 1)).isEqualTo("completed");
        JsonNode closing = get("/api/allocations/" + s.allocationId() + "/plan/history", s.employer()).body().get(trail.size() - 1);
        assertThat(closing.get("to_status").asText()).isEqualTo("COMPLETED");
        assertThat(closing.get("note").asText()).contains("still open");
    }

    @Test
    void whenEveryTaskIsCheckedOffThePlanIsReadyAndTheTrailSaysSo() {
        Setup s = accepted();
        // check every task off directly in the database, then complete without force
        jdbc.update("update plan_tasks set status = 'DONE', actual_minutes = estimated_minutes, completed_at = now(6) where allocation_id = ?", s.allocationId());
        JsonNode plan = get("/api/allocations/" + s.allocationId() + "/plan", s.employer()).body();
        assertThat(plan.get("completion").get("ready_to_complete").asBoolean()).isTrue();
        assertThat(post("/api/allocations/" + s.allocationId() + "/complete", s.employer(), null).status()).isEqualTo(200);
        JsonNode trail = get("/api/allocations/" + s.allocationId() + "/plan/history", s.employee()).body();
        assertThat(trail.get(trail.size() - 1).get("note").asText()).contains("every required task was checked off");
    }

    @Test
    void cancellingAnAcceptedAllocationClosesItsPlanAsCancelled() {
        Setup s = accepted();
        assertThat(post("/api/allocations/" + s.allocationId() + "/cancel", s.employer(), null).status()).isIn(200, 204);
        JsonNode plan = get("/api/allocations/" + s.allocationId() + "/plan", s.employee()).body();
        assertThat(plan.get("status").asText()).isEqualTo("CANCELLED");
        List<String> trail = events(s, s.employee());
        assertThat(trail.get(trail.size() - 1)).isEqualTo("cancelled");
    }

    @Test
    void theEmployersOverviewKeepsACompletedProjectWithItsFinalStatus() {
        Setup s = accepted();
        assertThat(post("/api/allocations/" + s.allocationId() + "/complete?force=true", s.employer(), null).status()).isEqualTo(200);
        JsonNode items = get("/api/plans/overview", s.employer()).body().get("items");
        boolean found = false;
        for (JsonNode i : items) if (i.get("allocation_id").asLong() == s.allocationId()) { found = true; assertThat(i.get("plan_status").asText()).isEqualTo("COMPLETED"); }
        assertThat(found).isTrue();
    }
}
