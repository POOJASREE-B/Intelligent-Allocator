package com.intelligentallocator.service;

import com.intelligentallocator.catalog.CatalogBootstrap;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Optional demo employees (SEED_DEMO=12), so the system can be tried without typing dozens of profiles. Nothing here is invented skill data:
 * every demo employee is built from a cluster of skills that the verified catalogue (ESCO / O*NET) says belong together - a seed technology
 * plus the skills most strongly related to it by occupation co-use. Only the levels, years and weekly capacity are random draws (seeded, so runs
 * are reproducible), and the profile says so. The accounts cannot be signed into (a random password nobody sees) and use the reserved domain
 * {@code @demo.invalid}. Existing demo accounts are left as they are.
 */
@Component
@Order(20)
public class DemoSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);
    static final String DEMO_DOMAIN = "demo.invalid";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final PasswordEncoder encoder;
    private final CatalogBootstrap catalog;
    private final int count;

    public DemoSeeder(JdbcTemplate jdbc, TransactionTemplate tx, PasswordEncoder encoder, CatalogBootstrap catalog, @Value("${app.demo.employees:0}") int count) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.encoder = encoder;
        this.catalog = catalog;
        this.count = Math.max(0, Math.min(count, 60));
    }

    @Override
    public void run(ApplicationArguments args) {
        if (count == 0) return;
        Thread t = new Thread(() -> {
            try {
                for (int waited = 0; waited < 1800 && !"ready".equals(catalog.state()); waited++) {
                    if ("failed".equals(catalog.state()) || "missing".equals(catalog.state())) { log.warn("Demo employees were not created: the skills catalogue is not available."); return; }
                    Thread.sleep(1000);
                }
                if (!"ready".equals(catalog.state())) return;
                List<String> made = create(count);
                log.info("Demo employees: {} created ({}); existing ones were left as they are.", made.size(), DEMO_DOMAIN);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.warn("Demo employees could not be created", e);
            }
        }, "demo-seeder");
        t.setDaemon(true);
        t.start();
    }

    List<String> create(int wanted) {
        Random rng = new Random(7);
        List<Map<String, Object>> pool = new ArrayList<>(jdbc.queryForList(
            "select id, label, label_key, category from skills where kind = 'TECHNOLOGY' order by popularity desc, id limit ?", Math.max(60, wanted * 6)));
        if (pool.isEmpty()) throw new IllegalStateException("The skill catalogue is empty");
        Collections.shuffle(pool, rng);
        Set<String> existing = new HashSet<>(jdbc.queryForList("select email from users where email like ?", String.class, "%@" + DEMO_DOMAIN));
        Set<Long> usedSeeds = new HashSet<>();
        List<String> created = new ArrayList<>();
        for (int number = 1; number <= wanted; number++) {
            String email = String.format("employee%02d@%s", number, DEMO_DOMAIN);
            if (existing.contains(email)) continue;
            Map<String, Object> seed = pool.stream().filter(s -> !usedSeeds.contains(((Number) s.get("id")).longValue())).findFirst().orElse(null);
            if (seed == null) break;
            long seedId = ((Number) seed.get("id")).longValue();
            usedSeeds.add(seedId);
            int size = 5 + rng.nextInt(5);            // 5..9 skills
            List<Map<String, Object>> related = jdbc.queryForList(
                "select s.id as id, s.label as label, s.label_key as label_key, r.strength as strength from skill_relations r join skills s on s.id = r.related_id "
              + "where r.skill_id = ? order by r.strength desc limit ?", seedId, size - 1);
            List<Map<String, Object>> cluster = new ArrayList<>();
            cluster.add(Map.of("id", seedId, "label", seed.get("label"), "label_key", seed.get("label_key"), "strength", 1.0));
            cluster.addAll(related);
            double years = Math.round((1 + rng.nextDouble() * 11) * 10) / 10.0;
            int capacity = new int[] {20, 30, 40, 40, 40}[rng.nextInt(5)];
            LocalDate availableFrom = LocalDate.now(ZoneOffset.UTC).plusDays(new int[] {0, 0, 7, 14, 30}[rng.nextInt(5)]);
            String category = (String) seed.get("category");
            String interests = category == null || category.isBlank() ? "[]" : "[\"" + category.replace("\\", "\\\\").replace("\"", "\\\"") + "\"]";
            String headline = "Works with " + seed.get("label") + " and related tools";
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            String hash = encoder.encode(UUID.randomUUID() + "aA1!");
            tx.executeWithoutResult(s -> {
                jdbc.update("insert into users (email, password_hash, role, full_name, is_active, created_at, token_version) values (?, ?, 'EMPLOYEE', ?, true, ?, 0)",
                    email, hash, "Demo Employee " + email.substring(8, 10), now);
                Long userId = jdbc.queryForObject("select id from users where email = ?", Long.class, email);
                jdbc.update("insert into employee_profiles (user_id, headline, bio, years_experience, interests, weekly_capacity_hours, available_from, open_to_work, updated_at) values (?, ?, ?, ?, ?, ?, ?, true, ?)",
                    userId, headline, "Demo profile: skills come from a cluster in the ESCO / O*NET catalogue; levels and hours are random draws. Not a real person.", years, interests, capacity, availableFrom, now);
                for (Map<String, Object> skill : cluster) {
                    double strength = ((Number) skill.get("strength")).doubleValue();
                    // Longer experience skews levels up; the closer a skill is to the seed, the more likely it is a core (higher) skill.
                    double centre = 1.0 + years / 5 + 1.2 * strength;
                    int level = (int) Math.min(5, Math.max(1, Math.round(centre + rng.nextGaussian() * 0.8)));
                    double skillYears = Math.round(Math.min(years, 0.5 + rng.nextDouble() * Math.max(0, years - 0.5)) * 10) / 10.0;
                    jdbc.update("insert into employee_skills (employee_id, skill_id, label, label_key, level, level_input, years, level_assumed, from_document, created_at) values (?, ?, ?, ?, ?, 'demo', ?, false, false, ?)",
                        userId, skill.get("id"), skill.get("label"), skill.get("label_key"), level, skillYears, now);
                }
            });
            created.add(email);
        }
        return created;
    }
}
