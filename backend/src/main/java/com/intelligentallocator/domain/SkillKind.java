package com.intelligentallocator.domain;

public enum SkillKind {
    TECHNOLOGY, KNOWLEDGE, SKILL;

    /** The lowercase form the API and the frontend use ("technology", "knowledge", "skill"). */
    public String value() { return name().toLowerCase(java.util.Locale.ROOT); }
}
