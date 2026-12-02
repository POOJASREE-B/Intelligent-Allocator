package com.intelligentallocator.service;

import com.intelligentallocator.domain.AuditLog;
import com.intelligentallocator.repository.AuditLogRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Separate bean so REQUIRES_NEW really applies (a call from inside the same bean would bypass the transaction proxy). */
@Component
public class AuditWriter {
    private final AuditLogRepository repo;

    public AuditWriter(AuditLogRepository repo) { this.repo = repo; }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void persist(AuditLog row) { repo.save(row); }
}
