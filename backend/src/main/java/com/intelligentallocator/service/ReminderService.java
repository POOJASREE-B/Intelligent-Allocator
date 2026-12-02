package com.intelligentallocator.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Nudges, once per day per subject: an employee with overdue tasks on an approved plan, and an employer whose submitted plan has waited
 * for a decision. Idempotent (asking twice on the same day creates nothing new), so it is safe to run hourly, to run on several instances
 * or to re-run after a failure. The earlier edition ran the same logic from a command line job.
 */
@Service
public class ReminderService {
    private static final Logger log = LoggerFactory.getLogger(ReminderService.class);
    static final int WAITING_DAYS = 2;           // a plan waiting this long for a decision is worth a nudge

    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;

    public ReminderService(JdbcTemplate jdbc, NotificationService notifications, TransactionTemplate tx, Clock clock, @Value("${app.reminders.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.tx = tx;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    void scheduled() {
        if (!enabled) return;
        try {
            Map<String, Integer> sent = sendReminders(LocalDate.now(clock));
            if (sent.get("overdue") + sent.get("waiting") > 0) log.info("reminders sent: {}", sent);
        } catch (RuntimeException e) {
            log.warn("reminder run failed; it will be tried again next hour", e);
        }
    }

    public Map<String, Integer> sendReminders(LocalDate today) {
        int overdue = 0, waiting = 0;
        LocalDateTime startOfToday = today.atStartOfDay();
        List<Map<String, Object>> late = jdbc.queryForList(
            "select t.allocation_id as allocation_id, count(*) as n, a.employee_id as employee_id, pr.title as title "
          + "from plan_tasks t join allocations a on a.id = t.allocation_id join allocation_plans p on p.allocation_id = t.allocation_id "
          + "join problems pr on pr.id = a.problem_id "
          + "where a.status = 'ACCEPTED' and p.approved_at is not null and t.status = 'TODO' and t.planned_date < ? "
          + "group by t.allocation_id, a.employee_id, pr.title", java.sql.Date.valueOf(today));
        for (Map<String, Object> row : late) {
            long allocationId = ((Number) row.get("allocation_id")).longValue();
            long employeeId = ((Number) row.get("employee_id")).longValue();
            long n = ((Number) row.get("n")).longValue();
            String link = "/plans/" + allocationId;
            if (already(employeeId, "reminder.overdue", link, startOfToday)) continue;
            tx.executeWithoutResult(s -> notifications.notify(employeeId, "reminder.overdue", n + (n > 1 ? " tasks are overdue" : " task is overdue"), (String) row.get("title"), link));
            overdue++;
        }
        List<Map<String, Object>> stuck = jdbc.queryForList(
            "select p.allocation_id as allocation_id, pr.employer_id as employer_id, pr.title as title, u.full_name as employee_name "
          + "from allocation_plans p join allocations a on a.id = p.allocation_id join problems pr on pr.id = a.problem_id join users u on u.id = a.employee_id "
          + "where p.status = 'SUBMITTED' and p.submitted_at < ? and a.status = 'ACCEPTED'", today.minusDays(WAITING_DAYS).atStartOfDay());
        for (Map<String, Object> row : stuck) {
            long allocationId = ((Number) row.get("allocation_id")).longValue();
            long employerId = ((Number) row.get("employer_id")).longValue();
            String link = "/plans/" + allocationId;
            if (already(employerId, "reminder.waiting", link, startOfToday)) continue;
            tx.executeWithoutResult(s -> notifications.notify(employerId, "reminder.waiting", row.get("employee_name") + "'s plan has waited for your decision", (String) row.get("title"), link));
            waiting++;
        }
        return Map.of("overdue", overdue, "waiting", waiting);
    }

    private boolean already(long userId, String kind, String link, LocalDateTime since) {
        Integer count = jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = ? and link = ? and created_at >= ?", Integer.class, userId, kind, link, since);
        return count != null && count > 0;
    }
}
