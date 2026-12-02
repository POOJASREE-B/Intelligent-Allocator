package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.intelligentallocator.config.AppProperties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Encryption at rest, checked where an attacker would look: the files on disk and the rows in the database, not the API. */
class EncryptionIT extends AbstractApiIT {
    @Autowired AppProperties props;

    private static final String SECRET_TEXT = resume("Kubernetes operator written for ZEBRA-CONFIDENTIAL-4412");

    private long upload(String token, String name, byte[] content) throws Exception {
        Raw r = upload(token, name, content, Map.of("kind", "RESUME"));
        assertThat(r.status()).as(r.text()).isEqualTo(201);
        return json.readTree(r.text()).get("id").asLong();
    }

    private Path fileOf(long employeeId, long documentId) {
        String storage = jdbc.queryForObject("select storage_name from documents where id = ?", String.class, documentId);
        return Path.of(props.upload().dir()).resolve(String.valueOf(employeeId)).resolve(storage);
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) if (haystack[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }

    @Test
    void storedFilesAreCiphertextAndStillDownloadAsTheOriginal() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        byte[] original = SECRET_TEXT.getBytes(StandardCharsets.UTF_8);
        long id = upload(worker, "cv.txt", original);
        byte[] onDisk = Files.readAllBytes(fileOf(userId(worker), id));
        assertThat(contains(onDisk, "ZEBRA-CONFIDENTIAL".getBytes(StandardCharsets.UTF_8))).as("the plain text is not on disk").isFalse();
        assertThat(onDisk.length).as("a version byte, a nonce and a tag are added").isGreaterThan(original.length);
        assertThat(download("/api/me/documents/" + id + "/download", worker).bytes()).as("the owner gets the original back").isEqualTo(original);
    }

    @Test
    void identicalFilesLookDifferentOnDisk() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        byte[] same = resume("the very same content").getBytes(StandardCharsets.UTF_8);
        long a = upload(worker, "one.txt", same);
        long b = upload(worker, "two.txt", same);
        assertThat(Files.readAllBytes(fileOf(userId(worker), a))).as("a fresh nonce per file").isNotEqualTo(Files.readAllBytes(fileOf(userId(worker), b)));
    }

    @Test
    void extractedTextAndBiosAreEncryptedInTheDatabase() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long id = upload(worker, "cv.txt", SECRET_TEXT.getBytes(StandardCharsets.UTF_8));
        String text = jdbc.queryForObject("select extracted_text from documents where id = ?", String.class, id);
        assertThat(text).startsWith("enc:v1:").doesNotContain("ZEBRA");

        assertThat(call("PUT", "/api/me/profile", worker, Map.of("bio", "My private bio ZEBRA-BIO-9921")).status()).isEqualTo(200);
        String bio = jdbc.queryForObject("select bio from employee_profiles where user_id = ?", String.class, userId(worker));
        assertThat(bio).startsWith("enc:v1:").doesNotContain("ZEBRA");
        assertThat(get("/api/me/profile", worker).body().get("bio").asText()).as("the API still shows it").isEqualTo("My private bio ZEBRA-BIO-9921");
    }

    @Test
    void aBioThatLooksLikeCiphertextIsStillEncryptedAndReadsBackUnchanged() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        String tricky = "enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
        assertThat(call("PUT", "/api/me/profile", worker, Map.of("bio", tricky)).status()).isEqualTo(200);
        assertThat(get("/api/me/profile", worker).body().get("bio").asText()).isEqualTo(tricky);
        assertThat(jdbc.queryForObject("select bio from employee_profiles where user_id = ?", String.class, userId(worker))).isNotEqualTo(tricky);
    }

    @Test
    void theTwoFactorSecretIsNotStoredInThePlain() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Resp setup = post("/api/account/mfa/setup", worker, null);
        assertThat(setup.status()).isEqualTo(200);
        String secret = setup.body().get("secret").asText();
        String stored = jdbc.queryForObject("select totp_secret_enc from users where id = ?", String.class, userId(worker));
        assertThat(stored).isNotBlank().doesNotContain(secret);
    }

    @Test
    void aFileCannotBeSwappedOrAlteredOnDisk() throws Exception {
        String alice = register(email("alice"), "EMPLOYEE").get("access_token").asText();
        String bob = register(email("bob"), "EMPLOYEE").get("access_token").asText();
        byte[] aliceContent = resume("Alice's own file").getBytes(StandardCharsets.UTF_8);       // only a real resume, certificate or paper is accepted
        long aliceDoc = upload(alice, "a.txt", aliceContent);
        long bobDoc = upload(bob, "b.txt", resume("Bob's own file").getBytes(StandardCharsets.UTF_8));
        Path alicePath = fileOf(userId(alice), aliceDoc);
        Path bobPath = fileOf(userId(bob), bobDoc);

        byte[] aliceBytes = Files.readAllBytes(alicePath);
        byte[] bobBytes = Files.readAllBytes(bobPath);
        // 1. someone with disk access copies Bob's file over Alice's: it is valid ciphertext, but bound to Bob and to its own name
        Files.write(alicePath, bobBytes);
        assertThat(download("/api/me/documents/" + aliceDoc + "/download", alice).status()).as("a swapped file is refused, not decrypted").isGreaterThanOrEqualTo(400);
        // 2. one flipped bit anywhere in the stored bytes
        byte[] flipped = Arrays.copyOf(aliceBytes, aliceBytes.length);
        flipped[flipped.length - 1] ^= 0x01;
        Files.write(alicePath, flipped);
        assertThat(download("/api/me/documents/" + aliceDoc + "/download", alice).status()).as("a changed file is refused").isGreaterThanOrEqualTo(400);
        // 3. put the real bytes back
        Files.write(alicePath, aliceBytes);
        assertThat(download("/api/me/documents/" + aliceDoc + "/download", alice).bytes()).isEqualTo(aliceContent);
    }

    @Test
    void anEncryptedValueMovedToAnotherColumnIsRefused() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long id = userId(worker);
        long doc;
        try { doc = upload(worker, "cv.txt", SECRET_TEXT.getBytes(StandardCharsets.UTF_8)); } catch (Exception e) { throw new IllegalStateException(e); }
        try {
            // an attacker with database write access copies the encrypted document text into the bio column
            jdbc.update("update employee_profiles set bio = (select extracted_text from documents where id = ?) where user_id = ?", doc, id);
            Resp profile = get("/api/me/profile", worker);
            // the value was sealed for a different column, so it must not decrypt there: it is withheld (not shown, no server error)
            assertThat(profile.status()).isEqualTo(200);
            assertThat(profile.body().toString()).doesNotContain("ZEBRA-CONFIDENTIAL-4412");
            assertThat(profile.body().path("bio").asText("")).isEmpty();
            // other people's lists keep working while that one row is damaged
            String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();
            assertThat(get("/api/employees", employer).status()).isEqualTo(200);
        } finally {
            jdbc.update("update employee_profiles set bio = null where user_id = ?", id);     // leave the shared test database clean
        }
    }
}
