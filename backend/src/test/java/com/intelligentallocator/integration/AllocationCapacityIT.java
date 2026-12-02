package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** The headline rule: an assignment that would take a person above 100% of their weekly capacity is rejected, even when requests race. */
class AllocationCapacityIT extends AbstractApiIT {

    @Test
    void sendingARequestNeverChangesTheEmployeesFreeHours() {
        String employerToken = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employeeToken = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employeeToken);
        setCapacity(employeeId, 10);

        // three requests of 10 h each against 10 free hours: nothing is reserved, so all three are sent
        for (int i = 0; i < 3; i++) {
            assertThat(allocate(employerToken, createProblem(employerToken, "Request " + i, 10), employeeId, 10).status()).isEqualTo(201);
        }
        Integer held = jdbc.queryForObject("select coalesce(sum(hours_per_week),0) from allocations where employee_id = ? and status = 'ACCEPTED'", Integer.class, employeeId);
        assertThat(held).as("hours committed by requests alone").isEqualTo(0);
        // a request for more than the free hours is still refused up front
        Resp tooMuch = allocate(employerToken, createProblem(employerToken, "Too big", 11), employeeId, 11);
        assertThat(tooMuch.status()).isEqualTo(409);
        assertThat(tooMuch.body().get("detail").asText()).contains("Not enough free capacity");
    }

    @Test
    void exactlyOneOfSixSimultaneousAcceptancesFitsInTenFreeHours() throws Exception {
        String employerToken = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employeeToken = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employeeToken);
        setCapacity(employeeId, 10);

        List<Long> allocationIds = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Resp r = allocate(employerToken, createProblem(employerToken, "Race project " + i, 10), employeeId, 10);
            assertThat(r.status()).isEqualTo(201);
            allocationIds.add(r.body().get("id").asLong());
        }

        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Resp>> futures = new ArrayList<>();
        for (long id : allocationIds) {
            Callable<Resp> task = () -> { start.await(); return post("/api/me/allocations/" + id + "/respond", employeeToken, Map.of("accept", true)); };
            futures.add(pool.submit(task));
        }
        start.countDown();
        int accepted = 0, refused = 0;
        for (Future<Resp> f : futures) {
            Resp r = f.get();
            if (r.status() == 200) accepted++;
            else if (r.status() == 409) refused++;
            else throw new AssertionError("unexpected status " + r.status() + " " + r.body());
        }
        pool.shutdown();

        assertThat(accepted).as("acceptances that went through").isEqualTo(1);
        assertThat(refused).as("acceptances refused for capacity").isEqualTo(5);
        Integer held = jdbc.queryForObject("select coalesce(sum(hours_per_week),0) from allocations where employee_id = ? and status = 'ACCEPTED'", Integer.class, employeeId);
        assertThat(held).as("hours held in the database").isEqualTo(10);
    }

    @Test
    void acceptingRechecksTheFreeHoursAtThatMoment() {
        String employerToken = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employeeToken = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employeeToken);
        setCapacity(employeeId, 20);

        long first = allocate(employerToken, createProblem(employerToken, "First", 15), employeeId, 15).body().get("id").asLong();
        long second = allocate(employerToken, createProblem(employerToken, "Second", 15), employeeId, 15).body().get("id").asLong();
        assertThat(post("/api/me/allocations/" + first + "/respond", employeeToken, Map.of("accept", true)).status()).isEqualTo(200);
        Resp late = post("/api/me/allocations/" + second + "/respond", employeeToken, Map.of("accept", true));
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.body().get("detail").asText()).contains("no longer have enough free hours");
        // the refused request stays open: declining it is still possible
        assertThat(post("/api/me/allocations/" + second + "/respond", employeeToken, Map.of("accept", false)).status()).isEqualTo(200);
    }

    @Test
    void exactlyOneHundredPercentIsAllowedAndOneHourMoreIsNot() {
        String employerToken = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employeeToken = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employeeToken);
        setCapacity(employeeId, 40);

        long a = allocate(employerToken, createProblem(employerToken, "Part one", 30), employeeId, 30).body().get("id").asLong();
        assertThat(post("/api/me/allocations/" + a + "/respond", employeeToken, Map.of("accept", true)).status()).isEqualTo(200);
        Resp tooMuch = allocate(employerToken, createProblem(employerToken, "Part two", 11), employeeId, 11);
        assertThat(tooMuch.status()).isEqualTo(409);
        assertThat(tooMuch.body().get("detail").asText()).contains("Not enough free capacity");
        long c = allocate(employerToken, createProblem(employerToken, "Part three", 10), employeeId, 10).body().get("id").asLong();
        assertThat(post("/api/me/allocations/" + c + "/respond", employeeToken, Map.of("accept", true)).status()).as("30 + 10 = 100%").isEqualTo(200);
        assertThat(allocate(employerToken, createProblem(employerToken, "Part four", 1), employeeId, 1).status()).as("101%").isEqualTo(409);
    }

    @Test
    void declining_a_request_leaves_the_hours_untouched_and_accepting_then_cancelling_gives_them_back() {
        String employerToken = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String employeeToken = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employeeToken);
        setCapacity(employeeId, 20);

        Resp first = allocate(employerToken, createProblem(employerToken, "First", 20), employeeId, 20);
        assertThat(first.status()).isEqualTo(201);
        long firstId = first.body().get("id").asLong();
        assertThat(allocate(employerToken, createProblem(employerToken, "Not blocked by a mere request", 5), employeeId, 5).status()).isEqualTo(201);

        assertThat(post("/api/me/allocations/" + firstId + "/respond", employeeToken, Map.of("accept", true)).status()).isEqualTo(200);
        assertThat(allocate(employerToken, createProblem(employerToken, "Blocked now", 5), employeeId, 5).status()).isEqualTo(409);

        assertThat(post("/api/allocations/" + firstId + "/cancel", employerToken, null).status()).isIn(200, 204);
        assertThat(allocate(employerToken, createProblem(employerToken, "Now fits", 5), employeeId, 5).status()).isEqualTo(201);
    }

    @Test
    void anotherEmployerCannotAllocateAgainstMyProblem() {
        String owner = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String stranger = register(email("emp"), "EMPLOYER").get("access_token").asText();
        long employeeId = userId(register(email("worker"), "EMPLOYEE").get("access_token").asText());
        setCapacity(employeeId, 40);
        long problemId = createProblem(owner, "Mine", 10);

        assertThat(allocate(stranger, problemId, employeeId, 10).status()).isIn(403, 404);
    }
}
