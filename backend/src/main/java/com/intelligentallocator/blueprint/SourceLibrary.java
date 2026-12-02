package com.intelligentallocator.blueprint;

import com.intelligentallocator.blueprint.Blueprint.Source;
import com.intelligentallocator.util.TextNorm;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reference links for every step and technology, read from {@code blueprint/sources.tsv}: publishers' own documentation and long-standing references.
 * Links that {@link SourceHealth} has seen answer "gone" (404 or 410) are left out until they work again, so a dead address is never offered.
 */
@Component
public class SourceLibrary implements ProjectBlueprint.Sources {
    private static final Logger log = LoggerFactory.getLogger(SourceLibrary.class);
    private final Map<String, List<Source>> byKey = new HashMap<>();
    private final SourceHealth health;

    public SourceLibrary(SourceHealth health) {
        this.health = health;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(SourceLibrary.class.getResourceAsStream("/blueprint/sources.tsv"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] p = line.split("\t");
                if (p.length == 4 && p[2].startsWith("https://")) byKey.computeIfAbsent(p[0], k -> new ArrayList<>()).add(new Source(p[1], p[2], p[3]));
            }
        } catch (IOException | RuntimeException e) {
            log.warn("The reference library could not be read; plans will have no links: {}", e.toString());
        }
    }

    /** Every address in the library, for the health check. */
    public List<String> allUrls() { return byKey.values().stream().flatMap(List::stream).map(Source::url).distinct().toList(); }

    private List<Source> live(List<Source> all) { return all == null ? List.of() : all.stream().filter(s -> !health.isGone(s.url())).toList(); }

    @Override public List<Source> forStep(String id) { return live(byKey.get("step:" + id)); }

    @Override public List<Source> forSkill(String label) {
        String key = "skill:" + TextNorm.compactKey(TextNorm.stripParenthetical(label == null ? "" : label));
        List<Source> exact = byKey.get(key);
        if (exact != null) return live(exact);
        // "Spring Boot framework" -> the longest library key that is contained in the name; a name must be a whole key, never a fragment of one
        String compact = TextNorm.compactKey(label == null ? "" : label);
        String best = null;
        for (String k : byKey.keySet()) {
            if (!k.startsWith("skill:")) continue;
            String name = k.substring(6);
            if (name.length() >= 4 && compact.startsWith(name) && (best == null || name.length() > best.length())) best = name;
        }
        return best == null ? List.of() : live(byKey.get("skill:" + best));
    }
}
