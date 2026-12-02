package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

class AnalyticsIT extends AbstractApiIT {

    @Test
    void utilisationReflectsAnAllocationAndNamesNobody() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(worker);
        setCapacity(employeeId, 40);
        Resp sent = allocate(employer, createProblem(employer, "Analytics", 40), employeeId, 40);
        assertThat(sent.status()).isEqualTo(201);
        // a request holds no hours: utilisation counts the allocation only once the employee has accepted it
        assertThat(post("/api/me/allocations/" + sent.body().get("id").asLong() + "/respond", worker, java.util.Map.of("accept", true)).status()).isEqualTo(200);

        Resp r = get("/api/analytics/utilization?weeks=6", employer);
        assertThat(r.status()).isEqualTo(200);
        JsonNode weeks = r.body().get("weeks");
        assertThat(weeks.size()).isEqualTo(6);
        // the allocation starts next Monday, so the week after the current one must hold at least its 40 hours and at least one person at or above 90%
        JsonNode nextWeek = weeks.get(1);
        assertThat(nextWeek.get("committed_hours").asLong()).isGreaterThanOrEqualTo(40);
        assertThat(nextWeek.get("people_at_or_above_90_percent").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(r.body().toString()).doesNotContain("@test.invalid");
    }

    @Test
    void skillsGapListsWhatOpenProjectsAsk() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        Resp r = get("/api/analytics/skills-gap?limit=5", employer);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("skills").isArray()).isTrue();
    }

    @Test
    void weeksOutOfRangeAreRefused() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        assertThat(get("/api/analytics/utilization?weeks=0", employer).status()).isIn(400, 422);
        assertThat(get("/api/analytics/utilization?weeks=999", employer).status()).isIn(400, 422);
    }
}
