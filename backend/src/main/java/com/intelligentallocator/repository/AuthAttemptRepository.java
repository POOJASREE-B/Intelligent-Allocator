package com.intelligentallocator.repository;

import com.intelligentallocator.domain.AuthAttempt;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthAttemptRepository extends JpaRepository<AuthAttempt, Long> {
    @Query("select count(a) from AuthAttempt a where a.attemptKey = :key and a.createdAt >= :since")
    long countSince(@Param("key") String key, @Param("since") LocalDateTime since);

    @Modifying @Query("delete from AuthAttempt a where a.attemptKey = :key")
    int deleteByKey(@Param("key") String key);

    @Modifying @Query("delete from AuthAttempt a where a.createdAt < :before")
    int pruneBefore(@Param("before") LocalDateTime before);
}
