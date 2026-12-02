package com.intelligentallocator.repository;

import com.intelligentallocator.domain.Document;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentRepository extends JpaRepository<Document, Long> {
    List<Document> findByEmployeeIdOrderByUploadedAtDesc(Long employeeId);
    List<Document> findByEmployeeIdInOrderByUploadedAtDesc(Collection<Long> employeeIds);
    long countByEmployeeId(Long employeeId);

    @Query("select d.employeeId, d.employeeSkillId from Document d where d.employeeId in :ids and d.employeeSkillId is not null")
    List<Object[]> proofLinks(@Param("ids") Collection<Long> ids);

    @Query("select d.employeeId, d.extractedText from Document d where d.employeeId in :ids and d.sharedWithEmployers = true and d.extractedText is not null")
    List<Object[]> sharedTexts(@Param("ids") Collection<Long> ids);

    @Query("select d.employeeId, count(d) from Document d where d.employeeId in :ids and d.sharedWithEmployers = true group by d.employeeId")
    List<Object[]> sharedCounts(@Param("ids") Collection<Long> ids);
}
