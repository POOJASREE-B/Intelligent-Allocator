package com.intelligentallocator.repository;

import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.AllocationStatus;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AllocationRepository extends JpaRepository<Allocation, Long> {
    List<Allocation> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);
    List<Allocation> findByProblemIdOrderByCreatedAtDesc(Long problemId);
    List<Allocation> findByProblemId(Long problemId);
    List<Allocation> findByEmployeeIdAndStatus(Long employeeId, AllocationStatus status);
    long countByEmployeeIdAndStatus(Long employeeId, AllocationStatus status);
    long countByProblemIdAndStatus(Long problemId, AllocationStatus status);
    long countByProblemIdAndStatusAndIdNot(Long problemId, AllocationStatus status, Long id);
    long countByStatus(AllocationStatus status);
    List<Allocation> findByStatusIn(Collection<AllocationStatus> statuses);
    long countByStatusIn(Collection<AllocationStatus> statuses);
    boolean existsByProblemIdAndEmployeeIdAndStatusIn(Long problemId, Long employeeId, Collection<AllocationStatus> statuses);
    long countByProblemIdAndStatusIn(Long problemId, Collection<AllocationStatus> statuses);

    @Query("select a from Allocation a, Problem p where p.id = a.problemId and p.employerId = :employerId order by a.createdAt desc")
    List<Allocation> findAllOfEmployer(@Param("employerId") Long employerId);

    @Query("select a from Allocation a, Problem p where p.id = a.problemId and p.employerId = :employerId and a.status = :status order by a.id desc")
    List<Allocation> findOfEmployerWithStatus(@Param("employerId") Long employerId, @Param("status") AllocationStatus status);

    @Query("select a.status, count(a) from Allocation a where a.problemId = :problemId group by a.status")
    List<Object[]> countsByStatusForProblem(@Param("problemId") Long problemId);

    @Query("select a.status, count(a) from Allocation a, Problem p where p.id = a.problemId and p.employerId = :employerId group by a.status")
    List<Object[]> countsByStatusForEmployer(@Param("employerId") Long employerId);

    /** Weekly hours already promised in [start, end] (ACCEPTED allocations only), per employee. */
    @Query("select a.employeeId, coalesce(sum(a.hoursPerWeek), 0) from Allocation a where a.employeeId in :ids and a.status in :statuses "
         + "and a.startDate <= :windowEnd and (a.endDate is null or a.endDate >= :windowStart) group by a.employeeId")
    List<Object[]> committedHours(@Param("ids") Collection<Long> ids, @Param("statuses") Collection<AllocationStatus> statuses,
                                  @Param("windowStart") LocalDate windowStart, @Param("windowEnd") LocalDate windowEnd);

    @Query("select a.employeeId, coalesce(sum(a.hoursPerWeek), 0) from Allocation a where a.employeeId in :ids and a.status in :statuses "
         + "and a.startDate <= :windowEnd and (a.endDate is null or a.endDate >= :windowStart) and a.id <> :excludeId group by a.employeeId")
    List<Object[]> committedHoursExcluding(@Param("ids") Collection<Long> ids, @Param("statuses") Collection<AllocationStatus> statuses,
                                           @Param("windowStart") LocalDate windowStart, @Param("windowEnd") LocalDate windowEnd,
                                           @Param("excludeId") Long excludeId);

    @Query("select count(a) from Allocation a where a.employeeId = :employeeId and a.status = com.intelligentallocator.domain.AllocationStatus.ACCEPTED")
    long countAcceptedAsEmployee(@Param("employeeId") Long employeeId);

    @Query("select count(a) from Allocation a, Problem p where p.id = a.problemId and p.employerId = :employerId "
         + "and a.status = com.intelligentallocator.domain.AllocationStatus.ACCEPTED")
    long countAcceptedAsEmployer(@Param("employerId") Long employerId);

    @Query("select count(a) from Allocation a, Problem p where p.id = a.problemId and a.employeeId = :employeeId and p.employerId = :employerId "
         + "and a.status in (com.intelligentallocator.domain.AllocationStatus.ACCEPTED, com.intelligentallocator.domain.AllocationStatus.COMPLETED)")
    long countAgreedBetween(@Param("employeeId") Long employeeId, @Param("employerId") Long employerId);
}
