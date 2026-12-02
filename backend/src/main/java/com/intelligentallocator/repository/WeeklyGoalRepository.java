package com.intelligentallocator.repository;

import com.intelligentallocator.domain.WeeklyGoal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WeeklyGoalRepository extends JpaRepository<WeeklyGoal, Long> {
    List<WeeklyGoal> findByAllocationIdOrderByWeekStartAscPositionAscIdAsc(Long allocationId);
    List<WeeklyGoal> findByAllocationIdAndWeekStartOrderByPositionAscIdAsc(Long allocationId, LocalDate weekStart);
}
