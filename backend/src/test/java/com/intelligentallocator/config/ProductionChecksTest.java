package com.intelligentallocator.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The start-up checks that stop a production server from running with development settings. */
class ProductionChecksTest {
    private static AppProperties props(String secret, String key, String publicUrl, String cors) {
        return new AppProperties("production", publicUrl, "./data", key, false, true, cors, new AppProperties.Jwt(secret, 30, 14, 30), new AppProperties.Upload("./data/uploads", 15),
            new AppProperties.Catalog("../data/raw", true), new AppProperties.Ranker("http://recommender:5000", 4000, true, ""), new AppProperties.Mail("a <a@b.co>"));
    }

    private static final String GOOD_SECRET = "x".repeat(48);
    private static final String GOOD_KEY = "q7H1u3c0m6nYb2ZkG8s4Wd5Rj9TfLpAe1VxCiO3NhUw";

    @Test
    void aProperlyConfiguredServerPasses() {
        assertThat(props(GOOD_SECRET, GOOD_KEY, "https://allocator.example.com", "").productionProblems("jdbc:mysql://db/allocator", "a-long-random-password")).isEmpty();
    }

    @Test
    void everyDevelopmentDefaultIsReported() {
        List<String> problems = props("short", "", "http://localhost:3000", "http://localhost:3000").productionProblems("jdbc:mysql://db/x", "allocator_dev_pw");
        assertThat(problems).hasSize(5);
        assertThat(String.join("\n", problems)).contains("JWT_SECRET").contains("DATA_ENCRYPTION_KEY").contains("DB_PASSWORD").contains("PUBLIC_URL").contains("CORS_ORIGINS");
    }

    @Test
    void theDevelopmentDatabasePasswordIsCaughtInTheUrlToo() {
        assertThat(props(GOOD_SECRET, GOOD_KEY, "https://a.example.com", "").productionProblems("jdbc:mysql://db/x?password=allocator_dev_pw", "other")).hasSize(1);
    }

    @Test
    void onlyTheWordProductionCountsAsProduction() {
        assertThat(props(GOOD_SECRET, GOOD_KEY, "https://a.example.com", "").isProduction()).isTrue();
        assertThat(new AppProperties("PRODUCTION ", "u", "d", "k", false, true, "", null, null, null, null, null).isProduction()).isTrue();
        assertThat(new AppProperties("development", "u", "d", "k", false, true, "", null, null, null, null, null).isProduction()).isFalse();
        assertThat(new AppProperties(null, "u", "d", "k", false, true, "", null, null, null, null, null).isProduction()).isFalse();
    }

    @Test
    void corsOriginsAreSplitAndTrimmed() {
        assertThat(props(GOOD_SECRET, GOOD_KEY, "https://a.example.com", " https://a.example.com , ,https://b.example.com ").corsOriginList())
            .containsExactly("https://a.example.com", "https://b.example.com");
    }
}
