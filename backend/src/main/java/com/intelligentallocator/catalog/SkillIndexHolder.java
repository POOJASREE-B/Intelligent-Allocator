package com.intelligentallocator.catalog;

import com.intelligentallocator.catalog.SkillIndex.Alias;
import com.intelligentallocator.catalog.SkillIndex.Relation;
import com.intelligentallocator.catalog.SkillIndex.SkillInfo;
import com.intelligentallocator.config.AppProperties;
import com.intelligentallocator.domain.SkillKind;
import com.intelligentallocator.exception.ApiException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Builds the {@link SkillIndex} once from the database and hands the same instance to every request until the catalogue changes. */
@Component
public class SkillIndexHolder {
    private static final Logger log = LoggerFactory.getLogger(SkillIndexHolder.class);
    private final JdbcTemplate jdbc;
    private final AppProperties props;
    private volatile SkillIndex index;
    private final Object lock = new Object();

    public SkillIndexHolder(JdbcTemplate jdbc, AppProperties props) { this.jdbc = jdbc; this.props = props; }

    /** @throws ApiException 503 while the catalogue is empty (first start, import still running) */
    public SkillIndex get() {
        SkillIndex current = index;
        if (current != null) return current;
        synchronized (lock) {
            if (index == null) {
                SkillIndex built = build();
                if (built.size() == 0) throw new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "The skills catalogue is still being prepared. Please try again in a minute.");
                index = built;
            }
            return index;
        }
    }

    /** Like {@link #get()} but returns null instead of failing when the catalogue is empty. */
    public SkillIndex getOrNull() {
        try { return get(); } catch (ApiException e) { return null; }
    }

    public void invalidate() {
        synchronized (lock) { index = null; }
    }

    /** Words that are ordinary writing, measured on the real CVs of the TalentCLEF corpus. Missing corpus = empty set (logged), never a failure. */
    private java.util.Set<String> ordinaryWords() {
        try {
            OrdinaryWords.Measured measured = OrdinaryWords.fromDirectory(java.nio.file.Path.of(props.catalog().rawDir()), OrdinaryWords.DEFAULT_MIN_SHARE);
            if (measured.stems().isEmpty()) log.warn("No usable CV corpus in {} ({} documents): single common words are not filtered by frequency", props.catalog().rawDir(), measured.documents());
            else log.info("Ordinary words measured on {} real CVs: {} word stems appear in at least {}% of them", measured.documents(), measured.stems().size(), Math.round(OrdinaryWords.DEFAULT_MIN_SHARE * 100));
            return measured.stems();
        } catch (Exception e) {
            log.warn("Could not measure ordinary words ({}); continuing without that filter", e.toString());
            return java.util.Set.of();
        }
    }

    private SkillIndex build() {
        long started = System.currentTimeMillis();
        List<SkillInfo> skills = jdbc.query("select id,label,kind,category,popularity,is_hot,reuse_level,is_cs from skills",
            (rs, i) -> new SkillInfo(rs.getLong(1), rs.getString(2), SkillKind.valueOf(rs.getString(3)).value(), rs.getString(4), rs.getInt(5), rs.getBoolean(6), rs.getString(7), rs.getBoolean(8)));
        List<Alias> aliases = new ArrayList<>();
        jdbc.query("select skill_id,alias from skill_aliases", rs -> { aliases.add(new Alias(rs.getLong(1), rs.getString(2))); });
        List<Relation> relations = new ArrayList<>();
        jdbc.query("select skill_id,related_id,strength from skill_relations", rs -> { relations.add(new Relation(rs.getLong(1), rs.getLong(2), rs.getDouble(3))); });
        SkillIndex built = new SkillIndex(skills, aliases, relations);
        built.setOrdinaryStems(ordinaryWords());
        log.info("Skill index built: {} skills, {} aliases, {} relations in {} ms", skills.size(), aliases.size(), relations.size(), System.currentTimeMillis() - started);
        return built;
    }
}
