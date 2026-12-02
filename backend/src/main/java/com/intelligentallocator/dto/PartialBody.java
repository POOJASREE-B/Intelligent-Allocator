package com.intelligentallocator.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.util.TextNorm;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * A request body where "field absent" and "field set to null" mean different things (partial updates: PUT /api/me/profile, PUT /problems/{id},
 * PUT /me/skills/{id}). Wraps the raw JSON and offers typed, range-checked reads that answer 422 with the field name on bad input.
 */
public final class PartialBody {
    private final JsonNode node;

    public PartialBody(JsonNode node) {
        if (node == null || !node.isObject()) throw ApiException.unprocessable("The request body must be a JSON object");
        this.node = node;
    }

    public static PartialBody of(JsonNode node) { return new PartialBody(node); }

    public boolean has(String field) { return node.has(field); }
    public boolean isNull(String field) { return node.has(field) && node.get(field).isNull(); }
    public JsonNode raw(String field) { return node.get(field); }
    public ObjectNode asObject() { return (ObjectNode) node; }

    public String text(String field, int min, int max) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return null;
        if (!v.isTextual()) throw bad(field, "must be text");
        String s = TextNorm.clean(v.asText()).trim();
        if (s.length() < min || s.length() > max) throw bad(field, min > 0 ? "must be " + min + " to " + max + " characters" : "must be at most " + max + " characters");
        return s;
    }

    public Double number(String field, double min, double max) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return null;
        if (!v.isNumber()) throw bad(field, "must be a number");
        double d = v.asDouble();
        if (d < min || d > max) throw bad(field, "must be between " + fmt(min) + " and " + fmt(max));
        return d;
    }

    public Integer integer(String field, int min, int max) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return null;
        if (!v.isIntegralNumber()) throw bad(field, "must be a whole number");
        int i = v.asInt();
        if (i < min || i > max) throw bad(field, "must be between " + min + " and " + max);
        return i;
    }

    public Boolean bool(String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return null;
        if (!v.isBoolean()) throw bad(field, "must be true or false");
        return v.asBoolean();
    }

    public LocalDate date(String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return null;
        try {
            return LocalDate.parse(v.asText());
        } catch (DateTimeParseException e) {
            throw bad(field, "must be a date like 2026-01-31");
        }
    }

    public List<String> textList(String field, int maxItems, int maxLen) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return null;
        if (!v.isArray() || v.size() > maxItems) throw bad(field, "must be a list of at most " + maxItems + " items");
        List<String> out = new ArrayList<>();
        for (JsonNode item : v) {
            String s = item.isTextual() ? TextNorm.clean(item.asText()).trim() : "";
            if (s.isEmpty() || s.length() > maxLen) throw bad(field, "items must be 1 to " + maxLen + " characters");
            out.add(s);
        }
        return out;
    }

    /** Any JSON scalar as the "level" input (number or text). */
    public Object scalar(String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) return null;
        if (v.isNumber()) return v.numberValue();
        return v.asText();
    }

    private static ApiException bad(String field, String why) { return ApiException.unprocessable(field + ": " + why); }
    private static String fmt(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d); }
}
