package com.intelligentallocator.service;

import java.sql.Date;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Workforce analytics: read-only aggregates over the allocation data. Nothing here names an employee, so the same numbers can be shown to every
 * employer and to administrators without widening who can see personal data.
 *
 * <p>Utilisation uses the same rule as the allocation check: only an ACCEPTED allocation holds its hours (a request holds nothing until it is accepted) for every week it touches
 * (conservative - a Wednesday-to-Wednesday assignment counts in both weeks). So a week above 100% here is a real conflict, never an artefact.
 */
@Service
public class AnalyticsService {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AnalyticsService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Capacity versus committed hours for each of the next {@code weeks} weeks, starting with the current (Monday-based) week. */
    @Transactional(readOnly = true)
    public Map<String, Object> utilisation(int weeks) {
        LocalDate monday = LocalDate.now(clock).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Number capacity = jdbc.queryForObject(
            "select coalesce(sum(p.weekly_capacity_hours), 0) from employee_profiles p join users u on u.id = p.user_id where u.is_active = true and u.role = 'EMPLOYEE'", Number.class);
        long capacityHours = capacity == null ? 0 : capacity.longValue();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < weeks; i++) {
            LocalDate start = monday.plusWeeks(i);
            LocalDate end = start.plusDays(6);
            Number committed = jdbc.queryForObject(
                "select coalesce(sum(hours_per_week), 0) from allocations where status = 'ACCEPTED' and start_date <= ? and (end_date is null or end_date >= ?)",
                Number.class, Date.valueOf(end), Date.valueOf(start));
            Number overloaded = jdbc.queryForObject(
                "select count(*) from (select a.employee_id from allocations a join employee_profiles p on p.user_id = a.employee_id "
              + "where a.status = 'ACCEPTED' and a.start_date <= ? and (a.end_date is null or a.end_date >= ?) "
              + "group by a.employee_id, p.weekly_capacity_hours having sum(a.hours_per_week) >= 0.9 * p.weekly_capacity_hours) t",
                Number.class, Date.valueOf(end), Date.valueOf(start));
            long hours = committed == null ? 0 : committed.longValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("week_start", start.toString());
            row.put("capacity_hours", capacityHours);
            row.put("committed_hours", hours);
            row.put("utilisation", capacityHours == 0 ? 0.0 : Math.round(1000.0 * hours / capacityHours) / 1000.0);
            row.put("people_at_or_above_90_percent", overloaded == null ? 0 : overloaded.longValue());
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("weeks", rows);
        out.put("note", "Counts people who can be allocated (active employees). Only ACCEPTED allocations hold hours; a pending request holds none.");
        return out;
    }

    /** What open projects ask for, against how many active employees have that skill at the level asked. Highest demand first. */
    @Transactional(readOnly = true)
    public Map<String, Object> skillsGap(int limit) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "select d.skill_id as skill_id, d.label as label, d.projects as projects, d.min_level as min_level, "
          + "(select count(distinct es.employee_id) from employee_skills es join users u on u.id = es.employee_id "
          + " where es.skill_id = d.skill_id and u.is_active = true and es.level >= d.min_level) as people "
          + "from (select r.skill_id as skill_id, min(r.label) as label, count(distinct r.problem_id) as projects, min(r.min_level) as min_level "
          + "      from problem_requirements r join problems p on p.id = r.problem_id "
          + "      where p.status = 'OPEN' and r.skill_id is not null and r.importance = 'MUST' group by r.skill_id) d "
          + "order by d.projects desc, d.label limit ?", limit);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            long projects = ((Number) r.get("projects")).longValue();
            long people = ((Number) r.get("people")).longValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("skill_id", r.get("skill_id"));
            row.put("skill", r.get("label"));
            row.put("open_projects_needing_it", projects);
            row.put("level_needed", ((Number) r.get("min_level")).intValue());
            row.put("people_with_it", people);
            row.put("gap", people < projects);
            out.add(row);
        }
        return Map.of("skills", out, "note", "Only must-have requirements of OPEN projects. 'people_with_it' counts active employees at or above the lowest level asked; it ignores their free hours.");
    }
}
