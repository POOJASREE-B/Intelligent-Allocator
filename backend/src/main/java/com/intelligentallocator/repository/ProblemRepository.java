package com.intelligentallocator.repository;

import com.intelligentallocator.domain.Problem;
import com.intelligentallocator.domain.ProblemStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProblemRepository extends JpaRepository<Problem, Long> {
    List<Problem> findByEmployerIdOrderByCreatedAtDesc(Long employerId);
    long countByEmployerIdAndStatus(Long employerId, ProblemStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Problem p where p.id = :id")
    Optional<Problem> lockById(@Param("id") Long id);
}
