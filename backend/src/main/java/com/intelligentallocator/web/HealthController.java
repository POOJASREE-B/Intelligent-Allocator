package com.intelligentallocator.web;

import com.intelligentallocator.catalog.CatalogBootstrap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final JdbcTemplate jdbc;
    private final CatalogBootstrap catalog;

    public HealthController(JdbcTemplate jdbc, CatalogBootstrap catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    /** Liveness + readiness: 200 only when the database answers and the skills catalogue is loaded. */
    @GetMapping("/api/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            Long skills = jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT 1 FROM skills LIMIT 1) t", Long.class);
            if (skills == null || skills == 0) {
                body.put("status", "starting");
                body.put("detail", "skill catalogue not loaded yet");
                body.put("catalogue", catalog.state());
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
            }
        } catch (RuntimeException e) {
            body.put("status", "down");
            body.put("detail", "database not reachable");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
        }
        body.put("status", "ok");
        return ResponseEntity.ok(body);
    }
}
