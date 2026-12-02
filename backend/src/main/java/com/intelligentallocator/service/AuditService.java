package com.intelligentallocator.service;

import com.intelligentallocator.domain.AuditLog;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.security.ClientContextFilter;
import com.intelligentallocator.util.ClientInfo;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The audit trail. Written in its own short transaction so a rolled-back request (a refused login, a failed upload) is still recorded,
 * and a failure to write the trail can never break the request itself.
 */
@Service
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private final AuditWriter writer;

    public AuditService(AuditWriter writer) { this.writer = writer; }

    public Entry action(String action) { return new Entry(action); }

    public void ok(String action, AuthUser actor) { action(action).actor(actor).write(); }
    public void ok(String action, User actor) { action(action).actor(actor).write(); }

    public final class Entry {
        private final AuditLog row = new AuditLog();
        private Map<String, Object> detail;

        private Entry(String action) { row.setAction(action); }

        public Entry actor(AuthUser u) { if (u != null) { row.setActorId(u.id()); row.setActorEmail(u.email()); row.setActorRole(u.role().name()); } return this; }
        public Entry actor(User u) { if (u != null) { row.setActorId(u.getId()); row.setActorEmail(u.getEmail()); row.setActorRole(u.getRole().name()); } return this; }
        public Entry actorEmail(String email) { row.setActorEmail(email); return this; }
        public Entry outcome(String outcome) { row.setOutcome(outcome); return this; }
        public Entry target(String type, Long id) { row.setTargetType(type); row.setTargetId(id); return this; }
        public Entry detail(String key, Object value) {
            if (detail == null) detail = new LinkedHashMap<>();
            detail.put(key, value);
            return this;
        }
        public void write() {
            row.setDetail(detail);
            row.setIp(ClientInfo.ip());
            row.setRequestId(MDC.get(ClientContextFilter.MDC_KEY));
            // A success is recorded only once the surrounding transaction has really committed; a refusal is recorded at once (the request may roll back).
            if ("ok".equals(row.getOutcome()) && TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { save(row); }
                });
            } else {
                save(row);
            }
        }
    }

    private void save(AuditLog row) {
        try {
            writer.persist(row);
        } catch (Exception e) {
            log.error("could not write audit record {}", row.getAction(), e);
        }
    }
}
