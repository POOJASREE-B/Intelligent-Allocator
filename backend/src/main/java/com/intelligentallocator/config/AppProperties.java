package com.intelligentallocator.config;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Everything configurable, bound from the "app." section of application.yml (override with environment variables). */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
    @DefaultValue("development") String environment,
    @DefaultValue("http://localhost:3000") String publicUrl,
    @DefaultValue("./data") String dataDir,
    @DefaultValue("") String dataEncryptionKey,
    boolean trustedProxy,
    @DefaultValue("true") boolean rateLimitEnabled,
    @DefaultValue("http://localhost:3000") String corsOrigins,
    Jwt jwt, Upload upload, Catalog catalog, Ranker ranker, Mail mail) {

    public record Jwt(@DefaultValue("") String secret, @DefaultValue("30") int accessMinutes, @DefaultValue("14") int refreshDays,
                      @DefaultValue("30") int resetTokenMinutes) {}
    public record Upload(@DefaultValue("./data/uploads") String dir, @DefaultValue("15") int maxMb) {
        public long maxBytes() { return maxMb * 1024L * 1024L; }
    }
    public record Catalog(@DefaultValue("../data/raw") String rawDir, @DefaultValue("true") boolean importOnStartup) {}
    public record Ranker(@DefaultValue("http://127.0.0.1:5000") String url, @DefaultValue("4000") int timeoutMs, @DefaultValue("true") boolean enabled,
                         @DefaultValue("") String token) {}
    public record Mail(@DefaultValue("Intelligent Allocator <no-reply@localhost>") String from) {}

    public boolean isProduction() { return "production".equalsIgnoreCase(environment == null ? "" : environment.trim()); }

    public List<String> corsOriginList() {
        List<String> out = new ArrayList<>();
        for (String o : Arrays.asList((corsOrigins == null ? "" : corsOrigins).split(","))) if (!o.isBlank()) out.add(o.trim());
        return out;
    }

    /** Settings that are fine on a laptop but not on a server. Empty = fine. */
    public List<String> productionProblems(String datasourceUrl, String datasourcePassword) {
        List<String> p = new ArrayList<>();
        if (jwt.secret() == null || jwt.secret().trim().length() < 32) p.add("JWT_SECRET must be a random string of at least 32 characters");
        if (dataEncryptionKey == null || dataEncryptionKey.isBlank()) p.add("DATA_ENCRYPTION_KEY must be set (32 random bytes, url-safe base64); it encrypts uploaded files, bios and extracted text");
        if ((datasourceUrl != null && datasourceUrl.contains("allocator_dev_pw")) || "allocator_dev_pw".equals(datasourcePassword)) p.add("the database still uses the development password (set DB_PASSWORD)");
        if (publicUrl.contains("localhost") || publicUrl.contains("127.0.0.1")) p.add("PUBLIC_URL must be the public address of the site (password-reset links use it)");
        if (corsOriginList().stream().anyMatch(o -> o.contains("localhost") || o.contains("127.0.0.1")))
            p.add("CORS_ORIGINS must not list localhost (leave it empty when the site is served from the same origin)");
        return p;
    }
}
