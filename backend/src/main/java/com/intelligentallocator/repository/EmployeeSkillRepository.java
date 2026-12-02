package com.intelligentallocator.repository;

import com.intelligentallocator.domain.EmployeeSkill;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeSkillRepository extends JpaRepository<EmployeeSkill, Long> {
    List<EmployeeSkill> findByEmployeeIdInOrderByLevelDescLabelAsc(Collection<Long> employeeIds);
    List<EmployeeSkill> findByEmployeeId(Long employeeId);
    Optional<EmployeeSkill> findByEmployeeIdAndLabelKey(Long employeeId, String labelKey);

    @Query("select s.labelKey from EmployeeSkill s where s.employeeId = :employeeId")
    Set<String> labelKeysOf(@Param("employeeId") Long employeeId);

    @Query("select s.skillId from EmployeeSkill s where s.employeeId = :employeeId and s.skillId is not null")
    Set<Long> catalogueSkillIdsOf(@Param("employeeId") Long employeeId);

    /** After a document is deleted: auto-added skills that no remaining document mentions go away (confirmed skills stay). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from EmployeeSkill s where s.employeeId = :employeeId and s.fromDocument = true and s.levelAssumed = true "
         + "and (s.skillId is null or s.skillId not in (select m.skillId from DocumentSkillMention m, Document d "
         + "where d.id = m.documentId and d.employeeId = :employeeId))")
    int deleteOrphanedAutoSkills(@Param("employeeId") Long employeeId);

    long countByEmployeeIdAndLevelAssumedTrue(Long employeeId);
}
