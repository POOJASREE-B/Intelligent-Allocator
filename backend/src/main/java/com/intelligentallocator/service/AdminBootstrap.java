package com.intelligentallocator.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Administrators cannot sign up through the public form (that would make every visitor a potential administrator), so the first one is
 * created at start-up from ADMIN_EMAIL / ADMIN_PASSWORD (the earlier edition had a {@code create-admin} command for the same job).
 * It only ever creates: an account that already exists is left exactly as it is, so changing the variables later never resets a password.
 * Remove ADMIN_PASSWORD from the environment once the account exists.
 */
@Component
@Order(5)
public class AdminBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;
    private final String name;

    public AdminBootstrap(JdbcTemplate jdbc, PasswordEncoder encoder, @Value("${app.admin.email:}") String email, @Value("${app.admin.password:}") String password,
                          @Value("${app.admin.name:Administrator}") String name) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.email = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        this.password = password == null ? "" : password;
        this.name = name == null || name.isBlank() ? "Administrator" : (name.strip().length() > 120 ? name.strip().substring(0, 120) : name.strip());
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isEmpty() || password.isEmpty()) return;
        if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") || email.length() > 254) {
            log.error("ADMIN_EMAIL is not a valid e-mail address; no administrator was created.");
            return;
        }
        List<String> problems = PasswordPolicy.problems(password);
        if (!problems.isEmpty()) {
            log.error("ADMIN_PASSWORD needs {}; no administrator was created.", String.join(", ", problems));
            return;
        }
        Integer existing = jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, email);
        if (existing != null && existing > 0) {
            log.info("Administrator setup: an account for {} already exists, nothing changed.", email);
            return;
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        jdbc.update("insert into users (email, password_hash, role, full_name, is_active, created_at, token_version, password_changed_at) values (?, ?, 'ADMIN', ?, true, ?, 0, ?)",
            email, encoder.encode(password), name, now, now);
        log.info("Administrator {} created. Sign in on the normal login page.", email);
    }
}
