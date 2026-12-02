package com.intelligentallocator.blueprint;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intelligentallocator.blueprint.Blueprint.Source;
import java.util.List;

/** Reference links are stored with the task as a small JSON array; a damaged value reads as "no links", never as an error, and only https:// addresses are ever returned (a tampered row cannot put a javascript: link on the page). */
public final class SourceJson {
    private SourceJson() {}
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static String write(List<Source> sources) {
        if (sources == null || sources.isEmpty()) return null;
        try { return MAPPER.writeValueAsString(sources); } catch (Exception e) { return null; }
    }

    public static List<Source> read(String json) {
        if (json == null || json.isBlank()) return List.of();
        try { return MAPPER.readValue(json, new TypeReference<List<Source>>() {}).stream().filter(x -> x != null && x.url() != null && x.url().startsWith("https://")).toList(); } catch (Exception e) { return List.of(); }
    }
}
