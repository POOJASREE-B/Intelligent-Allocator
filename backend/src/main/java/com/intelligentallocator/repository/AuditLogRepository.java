package com.intelligentallocator.repository;

import com.intelligentallocator.domain.AuditLog;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long>, JpaSpecificationExecutor<AuditLog> {
    long countByActionAndOutcomeNotAndCreatedAtGreaterThanEqual(String action, String outcome, LocalDateTime since);
    long countByOutcomeAndCreatedAtGreaterThanEqual(String outcome, LocalDateTime since);

    java.util.List<AuditLog> findTop1000ByActorIdOrderByIdDesc(Long actorId);

    /** Erasure: the trail keeps the fact that something happened, but no longer says whose e-mail it was. */
    @Modifying(flushAutomatically = true)
    @Query("update AuditLog a set a.actorEmail = null where a.actorId = :id or lower(a.actorEmail) = :email")
    int blankEmail(@Param("id") Long id, @Param("email") String lowerEmail);
}
