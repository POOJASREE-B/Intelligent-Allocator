package com.intelligentallocator.repository;

import com.intelligentallocator.domain.RankerModelRow;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RankerModelRepository extends JpaRepository<RankerModelRow, Long> {
    Optional<RankerModelRow> findFirstByActiveTrueOrderByIdDesc();

    @Modifying
    @Query("update RankerModelRow r set r.active = false where r.active = true")
    int deactivateAll();
}
