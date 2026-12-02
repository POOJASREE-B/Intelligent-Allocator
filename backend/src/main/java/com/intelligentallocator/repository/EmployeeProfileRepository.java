package com.intelligentallocator.repository;

import com.intelligentallocator.domain.EmployeeProfile;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeProfileRepository extends JpaRepository<EmployeeProfile, Long> {
    /** Row lock: allocation requests and answers for the same employee are serialised, so the capacity check cannot race. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from EmployeeProfile p where p.userId = :id")
    Optional<EmployeeProfile> lockById(@Param("id") Long id);

    @Query("select p.userId from EmployeeProfile p, User u where u.id = p.userId and u.role = com.intelligentallocator.domain.Role.EMPLOYEE "
         + "and u.active = true and p.openToWork = true")
    List<Long> visibleEmployeeIds();
}
