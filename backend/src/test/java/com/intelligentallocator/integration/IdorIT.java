package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Insecure direct object references: user B holds a valid token and guesses the ids of user A's records. Every answer must be "not found" or
 * "forbidden", never the record, and never a hint that the record exists.
 */
class IdorIT extends AbstractApiIT {
    private static final String MARKER = "ZEBRA-PRIVATE-MARKER-7731";

    private void refused(Raw r, String what) {
        assertThat(r.status()).as(what).isIn(403, 404);
        assertThat(r.text() == null ? "" : r.text()).as(what + " must not leak the record").doesNotContain(MARKER);
    }

    private long uploadDocument(String token, boolean shared) {
        Raw r = upload(token, "cv.txt", resume("Python developer. " + MARKER).getBytes(StandardCharsets.UTF_8), Map.of("kind", "RESUME", "shared_with_employers", String.valueOf(shared)));
        assertThat(r.status()).as(r.text()).isEqualTo(201);
        try { return json.readTree(r.text()).get("id").asLong(); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    @Test
    void anotherEmployeeCannotReadChangeOrDeleteMyDocuments() {
        String a = register(email("alice"), "EMPLOYEE").get("access_token").asText();
        String b = register(email("bob"), "EMPLOYEE").get("access_token").asText();
        long doc = uploadDocument(a, true);
        assertThat(get("/api/me/documents/" + doc, a).status()).isEqualTo(200);

        refused(rawAuth("GET", "/api/me/documents/" + doc, b, null, null), "read");
        refused(rawAuth("GET", "/api/me/documents/" + doc + "/download", b, null, null), "download");
        refused(rawAuth("PATCH", "/api/me/documents/" + doc, b, "application/json", "{\"title\":\"hacked\"}".getBytes(StandardCharsets.UTF_8)), "rename");
        refused(rawAuth("DELETE", "/api/me/documents/" + doc, b, null, null), "delete");
        assertThat(get("/api/me/documents/" + doc, a).body().get("title").asText()).as("the owner's document is untouched").isNotEqualTo("hacked");
        assertThat(get("/api/me/documents", b).body().size()).as("the list shows only my own documents").isZero();
    }

    @Test
    void anotherEmployeeCannotTouchMySkills() {
        String a = register(email("alice"), "EMPLOYEE").get("access_token").asText();
        String b = register(email("bob"), "EMPLOYEE").get("access_token").asText();
        Resp added = post("/api/me/skills", a, Map.of("label", "Python", "level", 4));
        assertThat(added.status()).isEqualTo(201);
        long skill = added.body().get("id").asLong();
        refused(rawAuth("PUT", "/api/me/skills/" + skill, b, "application/json", "{\"level\":1}".getBytes(StandardCharsets.UTF_8)), "change a skill");
        refused(rawAuth("DELETE", "/api/me/skills/" + skill, b, null, null), "delete a skill");
        assertThat(get("/api/me/skills", a).body().size()).isEqualTo(1);
        assertThat(get("/api/me/skills", b).body().size()).isZero();
    }

    @Test
    void anEmployerCannotDownloadADocumentTheEmployeeKeptPrivate() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        long id = userId(worker);
        long privateDoc = uploadDocument(worker, false);
        long sharedDoc = uploadDocument(worker, true);
        jdbc.update("update employee_profiles set open_to_work = true where user_id = ?", id);
        refused(rawAuth("GET", "/api/employees/" + id + "/documents/" + privateDoc + "/download", employer, null, null), "private document");
        assertThat(download("/api/employees/" + id + "/documents/" + sharedDoc + "/download", employer).status()).as("a shared document is visible").isEqualTo(200);
        // the same document id under somebody else's employee id must not work either
        String other = register(email("other"), "EMPLOYEE").get("access_token").asText();
        jdbc.update("update employee_profiles set open_to_work = true where user_id = ?", userId(other));
        refused(rawAuth("GET", "/api/employees/" + userId(other) + "/documents/" + sharedDoc + "/download", employer, null, null), "document id under another employee");
    }

    @Test
    void anEmployerCannotReadOrChangeAnotherEmployersProblemsOrAllocations() {
        String employer1 = register(email("emp1"), "EMPLOYER").get("access_token").asText();
        String employer2 = register(email("emp2"), "EMPLOYER").get("access_token").asText();
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long workerId = userId(worker);
        setCapacity(workerId, 40);
        long problem = createProblem(employer1, "Secret " + MARKER, 10);
        Resp allocation = allocate(employer1, problem, workerId, 10);
        assertThat(allocation.status()).as(String.valueOf(allocation.body())).isEqualTo(201);
        long allocationId = allocation.body().get("id").asLong();

        refused(rawAuth("GET", "/api/problems/" + problem, employer2, null, null), "read problem");
        refused(rawAuth("PUT", "/api/problems/" + problem, employer2, "application/json", "{\"title\":\"hacked\"}".getBytes(StandardCharsets.UTF_8)), "edit problem");
        refused(rawAuth("DELETE", "/api/problems/" + problem, employer2, null, null), "delete problem");
        refused(rawAuth("GET", "/api/problems/" + problem + "/matches", employer2, null, null), "matches of a problem");
        refused(rawAuth("GET", "/api/problems/" + problem + "/allocations", employer2, null, null), "allocations of a problem");
        refused(rawAuth("POST", "/api/allocations/" + allocationId + "/cancel", employer2, "application/json", "{}".getBytes(StandardCharsets.UTF_8)), "cancel");
        refused(rawAuth("POST", "/api/allocations/" + allocationId + "/complete", employer2, "application/json", "{}".getBytes(StandardCharsets.UTF_8)), "complete");
        refused(rawAuth("GET", "/api/allocations/" + allocationId + "/plan", employer2, null, null), "plan");
        refused(rawAuth("GET", "/api/allocations/" + allocationId + "/plan/export.csv", employer2, null, null), "plan export");
        refused(rawAuth("POST", "/api/allocations/" + allocationId + "/plan/review", employer2, "application/json", "{\"decision\":\"APPROVE\"}".getBytes(StandardCharsets.UTF_8)), "plan review");
        assertThat(allocate(employer2, problem, workerId, 5).status()).as("allocate against someone else's problem").isIn(403, 404);

        assertThat(get("/api/problems", employer2).body().toString()).doesNotContain(MARKER);
        assertThat(get("/api/allocations", employer2).body().toString()).doesNotContain(String.valueOf(allocationId) + ",\"problem");
        assertThat(get("/api/problems/" + problem, employer1).body().get("title").asText()).as("the owner's problem is untouched").startsWith("Secret");
    }

    @Test
    void anEmployeeCannotAnswerOrPlanSomeoneElsesAllocation() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String alice = register(email("alice"), "EMPLOYEE").get("access_token").asText();
        String mallory = register(email("mallory"), "EMPLOYEE").get("access_token").asText();
        setCapacity(userId(alice), 40);
        long problem = createProblem(employer, "Project", 10);
        long allocationId = allocate(employer, problem, userId(alice), 10).body().get("id").asLong();

        refused(rawAuth("POST", "/api/me/allocations/" + allocationId + "/respond", mallory, "application/json", "{\"accept\":true}".getBytes(StandardCharsets.UTF_8)), "accepting someone else's request");
        refused(rawAuth("GET", "/api/allocations/" + allocationId + "/plan", mallory, null, null), "reading the plan");
        refused(rawAuth("POST", "/api/allocations/" + allocationId + "/plan/tasks", mallory, "application/json", "{\"title\":\"injected task\",\"estimated_hours\":2}".getBytes(StandardCharsets.UTF_8)), "adding a task");
        assertThat(get("/api/me/allocations", mallory).body().size()).isZero();
        assertThat(get("/api/me/allocations", alice).body().get(0).get("status").asText()).as("still waiting for Alice").isEqualTo("PROPOSED");
    }

    @Test
    void notificationsBelongToTheirOwner() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String alice = register(email("alice"), "EMPLOYEE").get("access_token").asText();
        String mallory = register(email("mallory"), "EMPLOYEE").get("access_token").asText();
        setCapacity(userId(alice), 40);
        allocate(employer, createProblem(employer, "Project", 10), userId(alice), 10);
        JsonNode mine = get("/api/notifications", alice).body();
        assertThat(mine.get("items").size()).as("Alice was told about the request").isGreaterThan(0);
        long id = mine.get("items").get(0).get("id").asLong();
        refused(rawAuth("POST", "/api/notifications/" + id + "/read", mallory, "application/json", "{}".getBytes(StandardCharsets.UTF_8)), "marking someone else's notification");
        assertThat(get("/api/notifications", mallory).body().get("items").size()).isZero();
    }

    @Test
    void anAdministratorOnlyReadsWhatTheAdminScreensShowAndNoPasswordHashEverLeaves() {
        String admin = signInAdmin();
        register(email("someone"), "EMPLOYEE");
        String blob = get("/api/admin/users", admin).body().toString() + get("/api/admin/audit", admin).body().toString();
        assertThat(blob).doesNotContain("$argon2").doesNotContain("password_hash").doesNotContain("token_hash").doesNotContain("totp_secret");
    }
}
