package com.intelligentallocator.repository;

import com.intelligentallocator.domain.PlanTask;
import com.intelligentallocator.domain.TaskStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PlanTaskRepository extends JpaRepository<PlanTask, Long> {
    @Query("select t from PlanTask t where t.allocationId = :allocationId order by case when t.plannedDate is null then 1 else 0 end, t.plannedDate, t.id")
    List<PlanTask> findOfAllocation(@Param("allocationId") Long allocationId);

    List<PlanTask> findByAllocationIdIn(Collection<Long> ids);

    @Query("select t from PlanTask t where t.allocationId in :ids and t.plannedDate is not null order by t.plannedDate, t.id")
    List<PlanTask> findScheduledOf(@Param("ids") Collection<Long> ids);

    long countByAllocationIdAndStatus(Long allocationId, TaskStatus status);
}
