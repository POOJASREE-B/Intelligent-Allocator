package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Text that is meant to hurt: SQL, markup, control characters, path tricks, header injection, spoofed files. Nothing may crash, leak or execute. */
class HostileInputIT extends AbstractApiIT {
    private static final List<String> NASTY = List.of(
        "' OR '1'='1", "'; DROP TABLE users; --", "\" OR \"\"=\"", "1; SELECT SLEEP(5)", "admin'--", "%' UNION SELECT password_hash,2,3 FROM users --",
        "<script>alert(1)</script>", "<img src=x onerror=alert(1)>", "javascript:alert(1)", "{{7*7}}", "${7*7}", "${jndi:ldap://127.0.0.1/a}", "#{7*7}",
        "../../../../etc/passwd", "..\\..\\windows\\win.ini", "file:///etc/passwd", "\u0000", "a\u0000b", "\r\nX-Injected: yes", "%0d%0aX-Injected: yes",
        "\u202Eevil.txt", "\uFEFF", "\u200B\u200B\u200B", "A".repeat(10_000), "\uD83D\uDE00".repeat(500), "ǅ", "İ", "ß", "NaN", "-0", "1e999", "null", "undefined");

    private static final Pattern INTERNALS = Pattern.compile("Exception|\\bat (com|org|java)\\.|SQLSyntax|MySQL|hibernate|stack ?trace|/app/|\\.java:", Pattern.CASE_INSENSITIVE);

    private void sane(Raw r, String what) {
        assertThat(r.status()).as(what).isLessThan(500);
        assertThat(r.header("X-Injected")).as(what + " must not be able to add a header").isNull();
        assertThat(INTERNALS.matcher(r.text() == null ? "" : r.text()).find()).as(what + " must not show internals: " + r.text()).isFalse();
    }

    @Test
    void hostileTextInEveryFreeTextFieldNeverCausesAServerError() throws Exception {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long problem = createProblem(employer, "Base", 5);
        for (String nasty : NASTY) {
            Map<String, Object> problemBody = new LinkedHashMap<>(Map.of("title", nasty, "description", nasty + " padding padding padding", "team_size", 1, "hours_per_week", 5,
                "start_date", nextMonday().toString(), "end_date", nextMonday().plusWeeks(2).toString()));
            sane(rawAuth("POST", "/api/problems", employer, "application/json", json.writeValueAsBytes(problemBody)), "problem text " + abbreviate(nasty));
            sane(rawAuth("PUT", "/api/me/profile", worker, "application/json", json.writeValueAsBytes(Map.of("headline", nasty, "bio", nasty, "location", nasty))), "profile " + abbreviate(nasty));
            sane(rawAuth("POST", "/api/me/skills", worker, "application/json", json.writeValueAsBytes(Map.of("label", nasty, "level", 3, "notes", nasty))), "skill " + abbreviate(nasty));
            sane(rawAuth("POST", "/api/catalog/extract", worker, "application/json", json.writeValueAsBytes(Map.of("text", nasty))), "extract " + abbreviate(nasty));
            sane(rawAuth("GET", "/api/catalog/skills/search?q=" + java.net.URLEncoder.encode(nasty.length() > 500 ? nasty.substring(0, 500) : nasty, StandardCharsets.UTF_8), worker, null, null), "search " + abbreviate(nasty));
            sane(rawAuth("GET", "/api/employees?q=" + java.net.URLEncoder.encode(nasty.length() > 90 ? nasty.substring(0, 90) : nasty, StandardCharsets.UTF_8), employer, null, null), "directory " + abbreviate(nasty));
        }
        assertThat(get("/api/problems/" + problem, employer).status()).as("the database is intact after the SQL strings").isEqualTo(200);
        assertThat(get("/api/auth/me", employer).status()).isEqualTo(200);
    }

    @Test
    void textIsStoredAsTextAndReturnedAsJsonNeverAsMarkup() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        String xss = "<script>alert('x')</script>";
        Resp r = call("PUT", "/api/me/profile", worker, Map.of("headline", xss));
        assertThat(r.status()).isEqualTo(200);
        Raw raw = rawAuth("GET", "/api/me/profile", worker, null, null);
        assertThat(raw.header("Content-Type")).startsWith("application/json");
        assertThat(raw.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(raw.text()).as("the browser gets it as a JSON string, which it never executes").contains("headline");
    }

    @Test
    void injectionInLoginFieldsIsRejectedAndDoesNotLogAnyoneIn() {
        String address = email("victim");
        register(address, "EMPLOYEE");
        for (String nasty : List.of("' OR '1'='1", "admin'--", address + "' OR '1'='1", "*", "%", "a@b.co' UNION SELECT 1 --")) {
            Resp r = post("/api/auth/login", null, Map.of("email", nasty, "password", nasty));
            assertThat(r.status()).as(nasty).isIn(401, 422, 429);
        }
        Resp wrongType = post("/api/auth/login", null, Map.of("email", List.of("a@b.co"), "password", Map.of("$ne", "x")));
        assertThat(wrongType.status()).isIn(422, 400);
    }

    @Test
    void malformedBodiesGetCleanClientErrors() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        List<String> bodies = List.of("", "{", "}", "[]", "null", "\"text\"", "123", "{\"title\":", "{\"title\":null}", "{\"team_size\":\"many\"}", "\u0000\u0001\u0002", "<xml/>",
            "{\"title\":\"x\",\"title\":\"y\"}", "{\"hours_per_week\":1e99}", "{\"hours_per_week\":-1}", "{\"start_date\":\"not a date\"}", "{\"start_date\":\"2026-02-30\"}");
        for (String body : bodies) {
            for (String type : new String[] {"application/json", "text/plain", "application/xml", "application/x-www-form-urlencoded", null}) {
                sane(rawAuth("POST", "/api/problems", employer, type, body.getBytes(StandardCharsets.UTF_8)), "body '" + abbreviate(body) + "' as " + type);
            }
        }
    }

    @Test
    void methodOverridesAndOddVerbsDoNotReachHandlers() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        for (String method : List.of("TRACE", "OPTIONS", "HEAD", "PATCH", "DELETE", "PUT")) {
            Raw r = rawAuth(method, "/api/auth/me", employer, null, null);
            assertThat(r.status()).as(method).isIn(200, 204, 400, 401, 403, 404, 405);
            assertThat(r.text() == null ? "" : r.text()).doesNotContain("TRACE /api");
        }
        Raw override = raw("GET", "/api/auth/me", Map.of("Authorization", "Bearer " + employer, "X-HTTP-Method-Override", "DELETE"), null);
        assertThat(override.status()).isEqualTo(200);
        assertThat(rawAuth("GET", "/api/auth/me", employer, null, null).status()).as("the account still exists").isEqualTo(200);
    }

    @Test
    void pathTricksNeverReachFilesOrHiddenRoutes() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        for (String path : List.of("/api/../etc/passwd", "/api/%2e%2e/%2e%2e/etc/passwd", "/api/problems/..%2f..%2fadmin/users", "/api//problems", "/api/problems/1/../../admin/summary",
            "/api/problems;jsessionid=1", "/actuator/env", "/actuator/heapdump", "/actuator/beans", "/h2-console", "/api/admin/../auth/me", "/.env", "/.git/config", "/WEB-INF/web.xml")) {
            Raw r = rawAuth("GET", path, employer, null, null);
            assertThat(r.status()).as(path).isIn(400, 401, 403, 404, 405);
            assertThat(r.text() == null ? "" : r.text()).as(path).doesNotContain("root:").doesNotContain("JWT_SECRET").doesNotContain("password");
        }
    }

    // ------------------------------------------------------------------------------------------------ uploads
    private JsonNode uploaded(Raw r) throws Exception {
        assertThat(r.status()).as(r.text()).isEqualTo(201);
        return json.readTree(r.text());
    }

    @Test
    void uploadedFileNamesCannotEscapeTheFolderOrInjectHeaders() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        for (String name : List.of("../../../etc/cron.d/evil.txt", "..\\..\\evil.txt", "/etc/passwd", "C:\\Windows\\win.ini", "a\r\nX-Injected: yes.txt", "name\u0000.txt.exe",
            "\u202Egnp.exe.txt", ".htaccess", "con.txt", "a".repeat(400) + ".txt", "   ", ".", "..")) {
            Raw r = upload(worker, name, resume("plain text about Java").getBytes(StandardCharsets.UTF_8), Map.of());
            assertThat(r.status()).as(abbreviate(name)).isIn(201, 400, 422);
            if (r.status() != 201) continue;
            JsonNode doc = json.readTree(r.text());
            String stored = doc.get("original_filename").asText();
            assertThat(stored).doesNotContain("/").doesNotContain("\\").doesNotContain("\r").doesNotContain("\n").doesNotContain("\u0000").hasSizeLessThanOrEqualTo(200);
            Raw back = rawAuth("GET", "/api/me/documents/" + doc.get("id").asLong() + "/download", worker, null, null);
            assertThat(back.status()).isEqualTo(200);
            assertThat(back.header("X-Injected")).isNull();
            assertThat(back.header("Content-Disposition")).startsWith("attachment");
        }
    }

    @Test
    void aDownloadCanNeverBeTurnedIntoAPage() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        String html = "<html><body>" + resume("Python developer") + "<script>alert(document.cookie)</script></body></html>";       // a real resume, so it is accepted and can be downloaded again
        int served = 0;
        for (String[] file : new String[][] {{"page.html", "text/html"}, {"image.svg", "image/svg+xml"}, {"cv.pdf", "application/pdf"}, {"notes.txt", "text/plain"}, {"x.js", "application/javascript"}}) {
            Raw up = upload(worker, file[0], file[1], html.getBytes(StandardCharsets.UTF_8), Map.of());
            assertThat(up.status()).as(file[0] + " is stored or refused, never a crash: " + up.text()).isIn(201, 422);
            if (up.status() != 201) continue;
            served++;
            long id = json.readTree(up.text()).get("id").asLong();
            Raw r = rawAuth("GET", "/api/me/documents/" + id + "/download", worker, null, null);
            assertThat(r.status()).isEqualTo(200);
            assertThat(r.header("Content-Disposition")).as(file[0]).startsWith("attachment");
            assertThat(r.header("X-Content-Type-Options")).isEqualTo("nosniff");
            assertThat(r.header("Content-Security-Policy")).contains("default-src 'none'").contains("sandbox");
            assertThat(r.header("Content-Type")).as(file[0] + " is never served as an active type").doesNotContain("html").doesNotContain("svg").doesNotContain("javascript");
        }
        assertThat(served).as("at least the .html and .txt files are readable text").isGreaterThanOrEqualTo(2);
    }

    @Test
    void spoofedAndBrokenFilesAreHandledWithoutAServerError() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("fake.pdf", "this is not a pdf".getBytes(StandardCharsets.UTF_8));
        files.put("truncated.pdf", "%PDF-1.7\n1 0 obj\n<< /Type /Catalog".getBytes(StandardCharsets.UTF_8));
        files.put("fake.docx", "PK\u0003\u0004 not really a zip".getBytes(StandardCharsets.UTF_8));
        files.put("random.bin", new byte[] {1, 2, 3, (byte) 0xff, (byte) 0xfe, 0, 0, 7});
        files.put("whitespace.txt", "   \n\t  \n".getBytes(StandardCharsets.UTF_8));
        files.put("latin1.txt", "caf\u00e9 r\u00e9sum\u00e9 Java".getBytes(StandardCharsets.ISO_8859_1));
        files.put("utf16.txt", "Java developer".getBytes(StandardCharsets.UTF_16));
        files.put("noextension", "Python".getBytes(StandardCharsets.UTF_8));
        files.put("exe.pdf", new byte[] {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0});
        for (Map.Entry<String, byte[]> f : files.entrySet()) {
            Raw r = upload(worker, f.getKey(), f.getValue(), Map.of());
            assertThat(r.status()).as(f.getKey() + " -> " + r.text()).isIn(201, 422);
            assertThat(INTERNALS.matcher(r.text() == null ? "" : r.text()).find()).as(f.getKey() + ": " + r.text()).isFalse();
        }
        assertThat(get("/api/me/suggestions", worker).status()).isEqualTo(200);
    }

    @Test
    void uploadFieldsAreValidated() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        byte[] ok = "Java".getBytes(StandardCharsets.UTF_8);
        assertThat(upload(worker, "a.txt", ok, Map.of("kind", "VIRUS")).status()).isEqualTo(422);
        assertThat(upload(worker, "a.txt", ok, Map.of("title", "t".repeat(201))).status()).isEqualTo(422);
        assertThat(upload(worker, "a.txt", ok, Map.of("employee_skill_id", "999999999")).status()).isIn(404, 422);
        assertThat(upload(worker, "a.txt", ok, Map.of("employee_skill_id", "abc")).status()).isEqualTo(422);
        assertThat(upload(worker, "a.txt", new byte[0], Map.of()).status()).isEqualTo(422);
        assertThat(rawAuth("POST", "/api/me/documents", worker, "multipart/form-data; boundary=x", "--x--".getBytes(StandardCharsets.UTF_8)).status()).as("no file part").isEqualTo(422);
        assertThat(rawAuth("POST", "/api/me/documents", worker, "application/json", "{}".getBytes(StandardCharsets.UTF_8)).status()).isIn(415, 422);
    }

    private static String abbreviate(String s) {
        String t = s.replaceAll("\\p{Cntrl}", "?");
        return t.length() > 40 ? t.substring(0, 40) : t;
    }
}
