package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What an upload does for the profile. Only a resume, a certificate or a research paper is accepted; the skills found in it are added at
 * Intermediate and shown per document; anything else is refused with the reason, and nothing is kept.
 */
class DocumentSkillsIT extends AbstractApiIT {
    private Raw uploadText(String token, String name, String text) {
        return upload(token, name, "text/plain", text.getBytes(StandardCharsets.UTF_8), Map.of());
    }

    private static final String CERTIFICATE = "CERTIFICATE OF COMPLETION\nThis is to certify that Priya Nair has successfully completed the course Kubernetes Administration.\n"
        + "Credential ID: ABC-123456\nIssued by Example Academy on 12 March 2025. Valid until 12 March 2028.\n";

    private static final String PAPER = "Scheduling Containers at Scale\n\nAbstract\nWe study container scheduling with Kubernetes and Docker and evaluate it on SQL workloads.\n\n"
        + "Keywords: scheduling, containers\n\n1. Introduction\nScheduling is hard [1].\n\n2. Related Work\nSmith et al. [2] used heuristics.\n\n3. Methodology\nWe use Python.\n\n"
        + "4. Results\nLatency fell by a third.\n\n5. Conclusion\nWe presented a scheduler.\n\nReferences\n[1] A. Author, Journal of Systems, 2020. doi:10.1000/xyz\n";

    @Test
    void skillsFoundInAResumeAreAddedAtIntermediateMarkedAsAssumedAndShownPerDocument() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Raw r = uploadText(worker, "resume.txt", resume("Built things."));
        assertThat(r.status()).as(r.text()).isEqualTo(201);
        JsonNode doc = json.readTree(r.text());
        assertThat(doc.get("kind").asText()).as("the kind is detected, not taken from the client").isEqualTo("RESUME");
        assertThat(doc.get("auto_added").size()).isGreaterThanOrEqualTo(4);
        assertThat(doc.get("suggestions").size()).as("the skills found in this document").isGreaterThanOrEqualTo(4);

        JsonNode skills = get("/api/me/skills", worker).body();
        assertThat(skills.size()).isGreaterThanOrEqualTo(4);
        for (JsonNode s : skills) {
            assertThat(s.get("level").asInt()).as(s.get("label").asText()).isEqualTo(3);
            assertThat(s.get("level_assumed").asBoolean()).isTrue();
            assertThat(s.get("from_document").asBoolean()).isTrue();
        }
        JsonNode listed = get("/api/me/documents", worker).body();
        assertThat(listed.get(0).get("suggestions").size()).as("the list shows the skills of each document").isGreaterThanOrEqualTo(4);
    }

    @Test
    void aCertificateAndAResearchPaperAreAccepted() throws Exception {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Raw c = uploadText(worker, "cert.txt", CERTIFICATE);
        assertThat(c.status()).as(c.text()).isEqualTo(201);
        assertThat(json.readTree(c.text()).get("kind").asText()).isEqualTo("CERTIFICATE");
        Raw p = uploadText(worker, "paper.txt", PAPER);
        assertThat(p.status()).as(p.text()).isEqualTo(201);
        assertThat(json.readTree(p.text()).get("kind").asText()).isEqualTo("RESEARCH_PAPER");
    }

    @Test
    void aDocumentThatIsNotAResumeCertificateOrPaperIsRefusedEvenWhenItNamesSkills() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Raw r = uploadText(worker, "report.txt", "Project report. We built a library system with Java, Python, Docker and SQL on Kubernetes. The team split the work.");
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.text()).contains("Invalid document").contains("resume").contains("certificate").contains("research paper");
        assertThat(get("/api/me/documents", worker).body().size()).as("no row").isZero();
        assertThat(get("/api/me/skills", worker).body().size()).as("no skill").isZero();
    }

    @Test
    void aResumeThatNamesNoSkillSaysSo() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        String noSkills = "Jane Doe\njane@example.com\n\nSummary\nFriendly person.\n\nExperience\nShop assistant, 2020 - Present\nSold bread.\n\nEducation\nSchool, 2010 - 2016\n";
        Raw r = uploadText(worker, "cv.txt", noSkills);
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.text()).containsIgnoringCase("cannot find").containsIgnoringCase("skills");
        assertThat(get("/api/me/documents", worker).body().size()).isZero();
    }

    @Test
    void aFileWithNoReadableTextIsRefusedWithAReason() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        Raw r = upload(worker, "blank.txt", "text/plain", "   \n  \n".getBytes(StandardCharsets.UTF_8), Map.of());
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.text()).contains("Invalid document");
        Raw bytes = upload(worker, "photo.bin", "application/octet-stream", new byte[] {1, 2, 3, 4, 5, 6, 7, 8}, Map.of());
        assertThat(bytes.status()).isEqualTo(422);
        assertThat(get("/api/me/documents", worker).body().size()).isZero();
    }

    @Test
    void aSecondDocumentNeverOverwritesALevelTheEmployeeSet() {
        String worker = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        assertThat(post("/api/me/skills", worker, Map.of("label", "Java", "level", 5)).status()).isEqualTo(201);
        assertThat(uploadText(worker, "cv.txt", resume("Ten years of Java.")).status()).isEqualTo(201);
        JsonNode skills = get("/api/me/skills", worker).body();
        for (JsonNode s : skills) if (s.get("label").asText().equalsIgnoreCase("Java")) assertThat(s.get("level").asInt()).isEqualTo(5);
    }
}
