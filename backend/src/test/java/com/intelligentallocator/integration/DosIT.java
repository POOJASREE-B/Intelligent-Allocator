package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** Denial of service by size and shape: huge bodies, deep nesting, absurd paging, decompression bombs. The server must refuse cleanly and stay up. */
class DosIT extends AbstractApiIT {
    private static final String JSON = "application/json";

    private void stillHealthy() {
        assertThat(raw("GET", "/api/health", Map.of(), null).status()).as("the server is still answering").isEqualTo(200);
    }

    /** The server may answer 413 and hang up before the client has finished sending; both are a refusal. Returns 413 for either. */
    private static int statusOrClosed(java.util.function.IntSupplier call) {
        try {
            return call.getAsInt();
        } catch (IllegalStateException e) {
            if (e.getCause() instanceof java.io.IOException) return 413;
            throw e;
        }
    }

    @Test
    void anOversizedJsonBodyIsRefusedWith413() {
        byte[] big = ("{\"email\":\"a@b.co\",\"password\":\"" + "x".repeat(3_000_000) + "\"}").getBytes(StandardCharsets.UTF_8);
        assertThat(statusOrClosed(() -> rawAuth("POST", "/api/auth/login", null, JSON, big).status())).as("413, or the connection is closed before the body is read").isEqualTo(413);
        stillHealthy();
    }

    @Test
    void deeplyNestedJsonDoesNotCrashTheParser() {
        for (String open : List.of("[", "{\"a\":")) {
            byte[] body = (open.repeat(20_000)).getBytes(StandardCharsets.UTF_8);
            int status = rawAuth("POST", "/api/auth/login", null, JSON, body).status();
            assertThat(status).as("nesting with %s", open).isBetween(400, 499);
        }
        stillHealthy();
    }

    @Test
    void absurdPagingAndSizesAreRefused() {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        for (String query : List.of("page=0", "page=-5", "page=99999999999999999999", "size=100000", "size=-1", "size=abc", "page=1.5", "min_available_hours=999",
            "sort=" + "x".repeat(5000), "q=" + "a".repeat(20_000), "skill=" + "1,".repeat(500))) {
            int status = rawAuth("GET", "/api/employees?" + query, employer, null, null).status();   // raw: an oversized request line is answered by the container with a non-JSON page
            assertThat(status).as(query.length() > 40 ? query.substring(0, 40) : query).isBetween(400, 499);
        }
        assertThat(get("/api/notifications?limit=100000", employer).status()).isEqualTo(422);
        stillHealthy();
    }

    @Test
    void aVeryLongUrlOrHeaderIsRefusedNotProcessed() {
        int status = statusOrClosed(() -> raw("GET", "/api/catalog/skills/search?q=" + "a".repeat(60_000), Map.of(), null).status());
        assertThat(status).isIn(400, 401, 413, 414, 431, 422);
        stillHealthy();
    }

    @Test
    void aFileOverTheLimitIsRefusedAndNothingIsKept() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Raw r = upload(worker, "huge.txt", new byte[15 * 1024 * 1024 + 1024], Map.of());
        assertThat(r.status()).isEqualTo(413);
        assertThat(get("/api/me/documents", worker).body().size()).isZero();
        stillHealthy();
    }

    @Test
    void aDecompressionBombInAWordFileIsRefusedWithoutExhaustingMemory() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            byte[] chunk = new byte[1024 * 1024];
            Arrays.fill(chunk, (byte) 'a');
            for (int i = 0; i < 300; i++) zip.write(chunk);                     // 300 MB when unpacked, a few hundred KB packed
            zip.closeEntry();
        }
        assertThat(out.size()).as("the bomb really is small").isLessThan(2_000_000);
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Raw r = upload(worker, "bomb.docx", out.toByteArray(), Map.of());
        assertThat(r.status()).as("the file is kept but its text is not read, or it is refused; never a crash").isIn(201, 413, 422);
        if (r.status() == 201) assertThat(r.text()).doesNotContain("\"extraction_status\":\"OK\"");
        stillHealthy();
    }

    @Test
    void aZipWithThousandsOfTinyPartsIsNotUnpackedWithoutEnd() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < 6000; i++) {
                zip.putNextEntry(new ZipEntry("word/part" + i + ".xml"));
                zip.write('x');
                zip.closeEntry();
            }
        }
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        assertThat(upload(worker, "many.docx", out.toByteArray(), Map.of()).status()).isIn(201, 413, 422);
        stillHealthy();
    }

    @Test
    void anAccountCannotHoldMoreThanTheDocumentLimit() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        int created = 0;
        int last = 0;
        for (int i = 0; i < 62 && last != 409; i++) {
            last = upload(worker, "note" + i + ".txt", resume("note " + i).getBytes(StandardCharsets.UTF_8), Map.of()).status();
            if (last == 201) created++;
        }
        assertThat(last).isEqualTo(409);
        assertThat(created).isEqualTo(60);
    }

    @Test
    void manyParallelRequestsDoNotBreakTheServer() throws Exception {
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(16);
        try {
            List<java.util.concurrent.Future<Integer>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 160; i++) results.add(pool.submit(() -> get("/api/employees?q=python", employer).status()));
            for (var f : results) assertThat(f.get()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        stillHealthy();
    }
}
