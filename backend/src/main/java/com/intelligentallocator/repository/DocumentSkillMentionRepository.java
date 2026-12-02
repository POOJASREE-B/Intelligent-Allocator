package com.intelligentallocator.repository;

import com.intelligentallocator.domain.DocumentSkillMention;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentSkillMentionRepository extends JpaRepository<DocumentSkillMention, Long> {
    @Query("select d.employeeId, m.skillId from Document d, DocumentSkillMention m where m.documentId = d.id and d.employeeId in :ids")
    List<Object[]> mentionedSkills(@Param("ids") Collection<Long> ids);

    /** (mention, skill, document) rows for one employee, most-mentioned first. */
    @Query("select m, s, d from DocumentSkillMention m, Skill s, Document d where s.id = m.skillId and d.id = m.documentId "
         + "and d.employeeId = :employeeId order by m.occurrences desc, s.popularity desc")
    List<Object[]> suggestionsFor(@Param("employeeId") Long employeeId);
}
