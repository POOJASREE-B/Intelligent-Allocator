package com.intelligentallocator.repository;

import com.intelligentallocator.domain.AllocationPlan;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AllocationPlanRepository extends JpaRepository<AllocationPlan, Long> {
    List<AllocationPlan> findByAllocationIdIn(Collection<Long> ids);
}
