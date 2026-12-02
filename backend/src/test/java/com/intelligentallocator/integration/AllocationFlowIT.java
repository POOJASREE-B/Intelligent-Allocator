package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Accepting creates a realistic plan; the employer may edit it directly; the employee can log extra work that never changes the progress. */
class AllocationFlowIT extends AbstractApiIT {
    private record Setup(String employer, String employee, long allocationId) {}

    private Setup accepted(int hours) {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employee);
        setCapacity(employeeId, 40);
        long id = allocate(employer, createProblem(employer, "Flow project", hours), employeeId, hours).body().get("id").asLong();
        assertThat(post("/api/me/allocations/" + id + "/respond", employee, Map.of("accept", true)).status()).isEqualTo(200);
        return new Setup(employer, employee, id);
    }

    @Test
    void acceptingCreatesAnApprovedPlanWithRealisticDeadlines() {
        Setup s = accepted(20);
        JsonNode plan = get("/api/allocations/" + s.allocationId() + "/plan", s.employee()).body();
        assertThat(plan.get("auto_generated").asBoolean()).isTrue();
        assertThat(plan.get("status").asText()).isEqualTo("APPROVED");
        JsonNode tasks = plan.get("tasks");
        assertThat(tasks.size()).isGreaterThanOrEqualTo(3);
        assertThat(tasks.get(0).get("phase").asText()).isEqualTo("structure");
        assertThat(tasks.get(0).get("title").asText()).startsWith("Create the repository");
        assertThat(tasks.get(tasks.size() - 1).get("phase").asText()).isEqualTo("handover");
        java.util.List<String> phases = new java.util.ArrayList<>();
        for (JsonNode t : tasks) if (phases.isEmpty() || !phases.get(phases.size() - 1).equals(t.get("phase").asText())) phases.add(t.get("phase").asText());
        java.util.List<String> order = java.util.List.of("structure", "features", "build", "quality", "release", "handover");
        assertThat(phases).as("each phase appears once, in project order").isSubsetOf(order);
        assertThat(phases.stream().map(order::indexOf).toList()).isSorted();
        assertThat(tasks.get(0).get("sources").isArray()).isTrue();
        double dailyHours = plan.get("daily_hours").asDouble();
        java.util.Map<String, Double> perDay = new java.util.HashMap<>();
        for (JsonNode t : tasks) {
            LocalDate day = LocalDate.parse(t.get("planned_date").asText());
            assertThat(day.getDayOfWeek()).isNotIn(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
            assertThat(day).isBetween(LocalDate.parse(plan.get("start_date").asText()), LocalDate.parse(plan.get("end_date").asText()));
            assertThat(t.get("origin").asText()).isEqualTo("AUTO");
            perDay.merge(day.toString(), t.get("estimated_hours").asDouble(), Double::sum);
        }
        assertThat(perDay.values()).allSatisfy(h -> assertThat(h).isLessThanOrEqualTo(dailyHours + 1e-9));
    }

    @Test
    void theEmployerCanChangeThePlanDirectlyAndItStaysApproved() {
        Setup s = accepted(20);
        JsonNode before = get("/api/allocations/" + s.allocationId() + "/plan", s.employer()).body();
        long taskId = before.get("tasks").get(0).get("id").asLong();
        int revision = before.get("revision").asInt();
        Resp edit = call("PATCH", "/api/allocations/" + s.allocationId() + "/plan/tasks/" + taskId, s.employer(), Map.of("title", "Kick-off with the client"));
        assertThat(edit.status()).isEqualTo(200);
        assertThat(edit.body().get("status").asText()).isEqualTo("APPROVED");
        assertThat(edit.body().get("revision").asInt()).isEqualTo(revision + 1);
        Resp add = post("/api/allocations/" + s.allocationId() + "/plan/tasks", s.employer(), Map.of("title", "Security review", "estimated_hours", 1.0));
        assertThat(add.status()).isEqualTo(201);
        assertThat(add.body().get("status").asText()).isEqualTo("APPROVED");
    }

    @Test
    void theEmployeeCanLogExtraWorkWhichCountsAsHoursButNotAsProgress() {
        Setup s = accepted(20);
        jdbc.update("update allocations set start_date = ? where id = ?", LocalDate.now().minusDays(7), s.allocationId());   // work already under way
        JsonNode before = get("/api/allocations/" + s.allocationId() + "/plan", s.employee()).body();
        double percentBefore = before.get("summary").get("percent").asDouble();
        double spentBefore = before.get("summary").get("spent_hours").asDouble();
        Resp r = post("/api/allocations/" + s.allocationId() + "/plan/extra", s.employee(), Map.of("title", "Fixed a flaky deployment", "hours_spent", 2.5));
        assertThat(r.status()).isEqualTo(201);
        JsonNode summary = r.body().get("summary");
        assertThat(summary.get("extra_hours").asDouble()).isEqualTo(2.5);
        assertThat(summary.get("percent").asDouble()).as("extra work never changes the percent").isEqualTo(percentBefore);
        assertThat(summary.get("spent_hours").asDouble()).isEqualTo(spentBefore + 2.5);
        boolean flagged = false;
        for (JsonNode t : r.body().get("tasks")) if (t.get("is_extra").asBoolean()) flagged = true;
        assertThat(flagged).isTrue();
        // the employer cannot log extra work for the employee, and nobody can log it in the future
        assertThat(post("/api/allocations/" + s.allocationId() + "/plan/extra", s.employer(), Map.of("title", "Nope", "hours_spent", 1.0)).status()).isEqualTo(403);
        assertThat(post("/api/allocations/" + s.allocationId() + "/plan/extra", s.employee(),
            Map.of("title", "Future work", "hours_spent", 1.0, "day", LocalDate.now().plusDays(3).toString())).status()).isEqualTo(422);
    }
}
