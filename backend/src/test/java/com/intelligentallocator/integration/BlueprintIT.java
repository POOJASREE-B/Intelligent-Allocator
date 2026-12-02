package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BlueprintIT extends AbstractApiIT {
    private Map<String, Object> brief() {
        return Map.of("title", "Order tracker", "description", "Build an order tracking app.\n- Customers sign in and see their orders\n- Staff export reports of orders",
            "team_size", 1, "hours_per_week", 10, "start_date", nextMonday().toString(), "end_date", nextMonday().plusWeeks(6).toString());
    }

    @Test
    void thePreviewGivesPhasesAndRecommendedHoursAndSavesNothing() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        Integer before = jdbc.queryForObject("select count(*) from problems", Integer.class);
        Resp r = post("/api/problems/blueprint-preview", employer, brief());
        assertThat(r.status()).as(String.valueOf(r.body())).isEqualTo(200);
        JsonNode b = r.body();
        assertThat(b.get("phases").size()).isEqualTo(6);
        assertThat(b.get("recommended_hours_per_week").asInt()).isPositive();
        assertThat(b.get("recommended_weeks").asInt()).isEqualTo(7);
        assertThat(b.get("total_hours").asDouble()).isGreaterThan(b.get("subtotal_hours").asDouble());
        assertThat(jdbc.queryForObject("select count(*) from problems", Integer.class)).isEqualTo(before);
    }

    @Test
    void aBadBriefIsRefusedAndAnEmployeeCannotUseThePreview() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        assertThat(post("/api/problems/blueprint-preview", employer, Map.of("title", "x", "description", "short", "team_size", 1, "hours_per_week", 5)).status()).isEqualTo(422);
        assertThat(post("/api/problems/blueprint-preview", employee, brief()).status()).isEqualTo(403);
        assertThat(post("/api/problems/blueprint-preview", null, brief()).status()).isEqualTo(401);
    }

    @Test
    void onlyTheOwnerSeesAStoredProblemsBlueprint() {
        String owner = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String other = register(email("emp2"), "EMPLOYER").get("access_token").asText();
        long id = createProblem(owner, "Blueprint owner", 10);
        Resp mine = get("/api/problems/" + id + "/blueprint", owner);
        assertThat(mine.status()).isEqualTo(200);
        assertThat(mine.body().get("phases").size()).isEqualTo(6);
        assertThat(get("/api/problems/" + id + "/blueprint", other).status()).isIn(403, 404);
    }

    @Test
    void acceptedWorkGetsTheBlueprintStepsAsTasksWithPhasesAndSources() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employee);
        setCapacity(employeeId, 40);
        long id = allocate(employer, createProblem(employer, "Blueprint flow", 20), employeeId, 20).body().get("id").asLong();
        assertThat(post("/api/me/allocations/" + id + "/respond", employee, Map.of("accept", true)).status()).isEqualTo(200);
        JsonNode tasks = get("/api/allocations/" + id + "/plan", employee).body().get("tasks");
        assertThat(tasks.size()).isGreaterThan(5);
        assertThat(tasks.get(0).get("phase").asText()).isEqualTo("structure");
        for (JsonNode t : tasks) assertThat(t.get("phase").asText()).isNotBlank();
    }

    @Test
    void absurdDatesAreRefusedEverywhereTheyEnter() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        for (String[] d : new String[][] {{"0001-01-01", "2027-01-01"}, {"2027-01-01", "9999-12-31"}, {"2027-01-01", "2040-01-01"}}) {
            Map<String, Object> b = new java.util.HashMap<>(brief());
            b.put("start_date", d[0]); b.put("end_date", d[1]);
            assertThat(post("/api/problems", employer, b).status()).as(d[0] + ".." + d[1]).isEqualTo(422);
            assertThat(post("/api/problems/blueprint-preview", employer, b).status()).as("preview " + d[0] + ".." + d[1]).isEqualTo(422);
        }
        String employee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long problem = createProblem(employer, "Dates", 10);
        assertThat(allocateWith(employer, problem, userId(employee), "2027-01-04", "9999-12-31").status()).isEqualTo(422);
    }

    private Resp allocateWith(String token, long problemId, long employeeId, String start, String end) {
        return post("/api/problems/" + problemId + "/allocations", token, Map.of("employee_id", employeeId, "hours_per_week", 5, "start_date", start, "end_date", end));
    }
}
