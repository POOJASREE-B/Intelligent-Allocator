package com.intelligentallocator.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Starts the whole application on a random port against a throw-away MySQL 8.4 container and talks to it over real HTTP, so the tests exercise
 * the same filters, JSON naming, security rules and database locking as production. Skipped (not failed) when Docker is not available.
 * The recommender is switched off: matching then uses the built-in fallback ranker, which is all the workflow tests need.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.ranker.enabled=false", "app.rate-limit-enabled=false", "app.catalog.import-on-startup=false", "app.reminders.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class AbstractApiIT {
    static final String PASSWORD = "Str0ng-Passw0rd!";

    /**
     * One MySQL container for the whole test run (the "singleton container" pattern). It is started here and not by the JUnit extension on purpose:
     * the extension stops a static container after every test class, while Spring caches the application context between classes and keeps
     * pointing at the old, stopped container (every class after the first then fails with "Connection refused"). Testcontainers removes it when the JVM exits.
     */
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4").withDatabaseName("intelligent_allocator");

    static {
        if (org.testcontainers.DockerClientFactory.instance().isDockerAvailable()) MYSQL.start();
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.intelligentallocator.catalog.SkillIndexHolder skillIndexHolder;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    final ObjectMapper json = new ObjectMapper();
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /** The tests do not import the 30 MB ESCO / O*NET archives; a handful of real skill names is enough for "a document that names a skill". */
    @org.junit.jupiter.api.BeforeAll
    void seedSkillCatalogue() {
        Integer existing = jdbc.queryForObject("select count(*) from skills", Integer.class);
        if (existing != null && existing > 0) return;
        for (String label : new String[] {"Python", "Java", "Kubernetes", "SQL", "Docker"}) {
            String key = label.toLowerCase(java.util.Locale.ROOT);
            jdbc.update("insert into skills (label, label_key, kind, category, popularity, is_cs) values (?, ?, 'TECHNOLOGY', 'Software', 10, true)", label, key);
            Long id = jdbc.queryForObject("select id from skills where label_key = ?", Long.class, key);
            jdbc.update("insert into skill_aliases (skill_id, alias, alias_key) values (?, ?, ?)", id, label, key);
        }
        skillIndexHolder.invalidate();
    }

    /**
     * The database is shared by every test class in the run (see MYSQL above), and the sign-up limit (20 new accounts per address per hour) is kept in
     * the database. Without this reset the whole run would count as one address registering hundreds of accounts. Each test starts with an empty
     * counter; a test that checks the limit itself still sees it build up within that single test.
     */
    @org.junit.jupiter.api.BeforeEach
    void resetThrottleCounters() {
        jdbc.update("delete from auth_attempts");
    }

    record Resp(int status, JsonNode body) {}

    /** A response with its headers and raw text, for tests that look at headers or at bodies that are not JSON. */
    record Raw(int status, Map<String, List<String>> headers, String text) {
        String header(String name) {
            return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name)).findFirst().map(e -> String.join(", ", e.getValue())).orElse(null);
        }
    }

    record Bin(int status, byte[] bytes) {}

    /** Any request with any headers and any body bytes (no JSON handling), so hostile and malformed input can be sent exactly as written. */
    Raw raw(String method, String path, Map<String, String> headers, byte[] body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(60));
            headers.forEach(b::header);
            b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new Raw(r.statusCode(), r.headers().map(), r.body());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Raw rawAuth(String method, String path, String token, String contentType, byte[] body) {
        Map<String, String> h = new java.util.LinkedHashMap<>();
        if (token != null) h.put("Authorization", "Bearer " + token);
        if (contentType != null) h.put("Content-Type", contentType);
        return raw(method, path, h, body);
    }

    /** A small but real-looking resume (sections, contact line, dated job) that names the five seeded skills; {@code note} is added to the summary. */
    static String resume(String note) {
        return "Jane Doe\njane.doe@example.com\n+91 98765 43210\n\nSummary\nBackend engineer. " + note + "\n\nExperience\nBackend Engineer, Acme Software, 2020 - Present\n"
            + "Built services in Java and Python, deployed with Docker on Kubernetes, queries in SQL.\n\nEducation\nB.Tech Computer Science, 2016 - 2020\n\n"
            + "Skills\nJava, Python, Docker, SQL, Kubernetes\n";
    }

    /** POST /api/me/documents as multipart/form-data. */
    Raw upload(String token, String filename, byte[] content, Map<String, String> fields) { return upload(token, filename, "application/octet-stream", content, fields); }

    /** Same, with the Content-Type the client claims for the file (it is the client's word, never trusted). */
    Raw upload(String token, String filename, String claimedType, byte[] content, Map<String, String> fields) {
        String boundary = "----ia" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            for (Map.Entry<String, String> f : fields.entrySet()) {
                out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + f.getKey() + "\"\r\n\r\n" + f.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\nContent-Type: " + claimedType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(content);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return rawAuth("POST", "/api/me/documents", token, "multipart/form-data; boundary=" + boundary, out.toByteArray());
    }

    Bin download(String path, String token) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(60));
            if (token != null) b.header("Authorization", "Bearer " + token);
            HttpResponse<byte[]> r = http.send(b.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            return new Bin(r.statusCode(), r.body());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Creates an administrator directly in the database (the public sign-up cannot) and signs in. */
    String signInAdmin() {
        String address = email("admin");
        jdbc.update("insert into users (email, password_hash, role, full_name, is_active, created_at, token_version) values (?, ?, 'ADMIN', 'Root', true, now(6), 0)",
            address, passwordEncoder.encode(PASSWORD));
        return post("/api/auth/login", null, Map.of("email", address, "password", PASSWORD)).body().get("access_token").asText();
    }

    /** Send a request; token and body may be null. */
    Resp call(String method, String path, String token, Object body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json");
            if (token != null) b.header("Authorization", "Bearer " + token);
            b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode node = r.body() == null || r.body().isBlank() ? json.nullNode() : json.readTree(r.body());
            return new Resp(r.statusCode(), node);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Resp get(String path, String token) { return call("GET", path, token, null); }
    Resp post(String path, String token, Object body) { return call("POST", path, token, body); }

    static String email(String prefix) { return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.invalid"; }

    /** Registers an account and returns its tokens ({@code access_token}, {@code refresh_token}). */
    JsonNode register(String email, String role) {
        Map<String, Object> body = new java.util.LinkedHashMap<>(Map.of("email", email, "password", PASSWORD, "full_name", "Test " + role, "role", role));
        if (role.equals("EMPLOYER")) body.put("company", "Test Co");
        Resp r = post("/api/auth/register", null, body);
        if (r.status() != 201) throw new AssertionError("register failed: " + r.status() + " " + r.body());
        return r.body();
    }

    long userId(String token) { return get("/api/auth/me", token).body().get("id").asLong(); }

    /** The Monday after today: every allocation in the tests starts on or after it, so "available from" and past-date rules never interfere. */
    static LocalDate nextMonday() { return LocalDate.now().with(TemporalAdjusters.next(java.time.DayOfWeek.MONDAY)); }

    long createProblem(String employerToken, String title, int hours) {
        Map<String, Object> body = Map.of("title", title, "description", "A project description that is long enough to pass validation.", "team_size", 1,
            "hours_per_week", hours, "start_date", nextMonday().toString(), "end_date", nextMonday().plusWeeks(4).toString());
        Resp r = post("/api/problems", employerToken, body);
        if (r.status() != 201) throw new AssertionError("create problem failed: " + r.status() + " " + r.body());
        return r.body().get("id").asLong();
    }

    Resp allocate(String employerToken, long problemId, long employeeId, int hours) {
        return post("/api/problems/" + problemId + "/allocations", employerToken,
            Map.of("employee_id", employeeId, "hours_per_week", hours, "start_date", nextMonday().toString(), "end_date", nextMonday().plusWeeks(4).toString()));
    }

    void setCapacity(long employeeId, int hours) {
        jdbc.update("update employee_profiles set weekly_capacity_hours = ?, open_to_work = true, available_from = null where user_id = ?", hours, employeeId);
    }
}
