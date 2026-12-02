package com.intelligentallocator.repository;

import com.intelligentallocator.domain.CatalogMeta;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CatalogMetaRepository extends JpaRepository<CatalogMeta, Long> {
    List<CatalogMeta> findAllByOrderByDatasetAsc();
}
