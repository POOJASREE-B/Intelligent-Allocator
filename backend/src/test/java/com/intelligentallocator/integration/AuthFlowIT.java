package com.intelligentallocator.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Sign-up, sign-in and the refresh-token rules. */
class AuthFlowIT extends AbstractApiIT {

    @Test
    void weakPasswordsAndDuplicateEmailsAreRefused() {
        String address = email("dup");
        Resp weak = post("/api/auth/register", null, Map.of("email", address, "password", "short", "full_name", "A B", "role", "EMPLOYEE"));
        assertThat(weak.status()).isEqualTo(422);

        register(address, "EMPLOYEE");
        Resp again = post("/api/auth/register", null, Map.of("email", address, "password", PASSWORD, "full_name", "A B", "role", "EMPLOYEE"));
        assertThat(again.status()).isEqualTo(409);
    }

    @Test
    void nobodyCanRegisterAsAdministrator() {
        Resp r = post("/api/auth/register", null, Map.of("email", email("sneaky"), "password", PASSWORD, "full_name", "A B", "role", "ADMIN"));
        assertThat(r.status()).isIn(400, 422);
    }

    @Test
    void wrongPasswordAndUnknownAccountLookTheSame() {
        String address = email("worker");
        register(address, "EMPLOYEE");
        Resp wrong = post("/api/auth/login", null, Map.of("email", address, "password", "Wrong-Passw0rd!"));
        Resp unknown = post("/api/auth/login", null, Map.of("email", email("ghost"), "password", PASSWORD));
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(unknown.status()).isEqualTo(401);
        assertThat(wrong.body().get("detail").asText()).isEqualTo(unknown.body().get("detail").asText());
    }

    @Test
    void refreshTokensRotateAndReuseEndsEverySession() {
        JsonNode first = register(email("worker"), "EMPLOYEE");
        String firstRefresh = first.get("refresh_token").asText();

        Resp rotated = post("/api/auth/refresh", null, Map.of("refresh_token", firstRefresh));
        assertThat(rotated.status()).isEqualTo(200);
        String secondRefresh = rotated.body().get("refresh_token").asText();
        assertThat(secondRefresh).isNotEqualTo(firstRefresh);

        // presenting the already-used token is treated as theft ...
        assertThat(post("/api/auth/refresh", null, Map.of("refresh_token", firstRefresh)).status()).isEqualTo(401);
        // ... so the legitimate newer token stops working too
        assertThat(post("/api/auth/refresh", null, Map.of("refresh_token", secondRefresh)).status()).isEqualTo(401);
    }

    @Test
    void signingOutEverywhereKillsTheOldAccessToken() {
        JsonNode tokens = register(email("worker"), "EMPLOYEE");
        String old = tokens.get("access_token").asText();
        assertThat(get("/api/auth/me", old).status()).isEqualTo(200);

        Resp renewed = post("/api/auth/logout-all", old, null);
        assertThat(renewed.status()).isEqualTo(200);
        assertThat(get("/api/auth/me", old).status()).isEqualTo(401);
        assertThat(get("/api/auth/me", renewed.body().get("access_token").asText()).status()).isEqualTo(200);
    }

    @Test
    void errorsHaveTheShapeTheFrontendExpects() {
        Resp r = get("/api/me/profile", null);
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.body().has("detail")).isTrue();
        assertThat(r.body().get("detail").isTextual()).isTrue();
    }
}
