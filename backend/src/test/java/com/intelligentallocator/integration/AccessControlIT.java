package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** Role-based access control and token handling, checked over real HTTP. */
class AccessControlIT extends AbstractApiIT {
    @Test
    void protectedEndpointsNeedAToken() {
        assertThat(get("/api/me/profile", null).status()).isEqualTo(401);
        assertThat(get("/api/problems", null).status()).isEqualTo(401);
        assertThat(get("/api/admin/users", null).status()).isEqualTo(401);
        assertThat(get("/api/analytics/utilization", null).status()).isEqualTo(401);
    }

    @Test
    void eachRoleSeesOnlyItsOwnEndpoints() {
        String employee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        String employer = register(email("emp"), "EMPLOYER").get("access_token").asText();

        assertThat(get("/api/me/profile", employee).status()).isEqualTo(200);
        assertThat(get("/api/problems", employee).status()).as("employee on an employer endpoint").isEqualTo(403);
        assertThat(get("/api/me/profile", employer).status()).as("employer on an employee endpoint").isEqualTo(403);
        assertThat(get("/api/admin/summary", employee).status()).isEqualTo(403);
        assertThat(get("/api/admin/summary", employer).status()).isEqualTo(403);
        assertThat(get("/api/analytics/utilization", employee).status()).as("analytics are for employers and admins").isEqualTo(403);
        assertThat(get("/api/analytics/utilization", employer).status()).isEqualTo(200);
    }

    @Test
    void forgedAndTamperedTokensAreRejected() throws Exception {
        String good = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        assertThat(get("/api/me/profile", good).status()).isEqualTo(200);

        String[] parts = good.split("\\.");
        // change a character in the middle of the signature (the last character carries unused bits and could be ignored by a decoder)
        char mid = parts[2].charAt(10);
        String tampered = parts[0] + "." + parts[1] + "." + parts[2].substring(0, 10) + (mid == 'A' ? 'B' : 'A') + parts[2].substring(11);
        assertThat(get("/api/me/profile", tampered).status()).as("signature changed").isEqualTo(401);

        // "alg":"none" - a token with no signature at all
        Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
        String header = enc.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String unsigned = header + "." + parts[1] + ".";
        assertThat(get("/api/me/profile", unsigned).status()).as("alg none").isEqualTo(401);
        assertThat(get("/api/me/profile", "not-a-token").status()).isEqualTo(401);
    }

    @Test
    void adminsCannotOpenAnEmployeesDocuments() {
        String employee = register(email("worker"), "EMPLOYEE").get("access_token").asText();
        long employeeId = userId(employee);
        // The document routes are EMPLOYEE-only and the directory routes EMPLOYER-only, so an administrator reaches neither.
        String admin = signInAdmin();
        assertThat(get("/api/me/documents", admin).status()).isEqualTo(403);
        assertThat(get("/api/employees/" + employeeId + "/documents/1/download", admin).status()).isEqualTo(403);
    }
}
