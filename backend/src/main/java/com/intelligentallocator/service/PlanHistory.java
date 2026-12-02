package com.intelligentallocator.service;

import com.intelligentallocator.domain.PlanStatus;
import com.intelligentallocator.dto.PlanDtos.PlanEventOut;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The append-only record of a plan's life: every status change and every notable event (drafted, submitted, approved, edited, extra work,
 * all tasks done, completed, cancelled) with who did it and when. It only inserts and reads; nothing here updates or deletes a row, so the
 * trail can be shown to both sides and to an auditor as it happened. Written in the same transaction as the change it describes.
 */
@Component
public class PlanHistory {
    private final JdbcTemplate jdbc;

    public PlanHistory(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void record(long allocationId, String event, PlanStatus from, PlanStatus to, Long actorId, String actorRole, String note, int revision) {
        String text = note == null ? null : (note.length() > 500 ? note.substring(0, 500) : note);
        jdbc.update("insert into plan_status_events (allocation_id, event, from_status, to_status, actor_id, actor_role, note, revision, created_at) values (?,?,?,?,?,?,?,?,?)",
            allocationId, event, from == null ? null : from.name(), to.name(), actorId, actorRole, text, revision, Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC)));
    }

    public List<PlanEventOut> list(long allocationId) {
        return jdbc.query("select e.id, e.event, e.from_status, e.to_status, u.full_name, e.actor_role, e.note, e.revision, e.created_at from plan_status_events e "
            + "left join users u on u.id = e.actor_id where e.allocation_id = ? order by e.id", (rs, i) -> new PlanEventOut(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
            rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8), rs.getTimestamp(9).toLocalDateTime()), allocationId);
    }
}
