package com.intelligentallocator.repository;

import com.intelligentallocator.domain.Skill;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SkillRepository extends JpaRepository<Skill, Long> {
    /** Skills inside the computing scope: the ones that can be offered, searched and found in documents. */
    long countByCsTrue();
}
