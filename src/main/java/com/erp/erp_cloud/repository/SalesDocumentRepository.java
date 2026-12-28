package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.SalesDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** FE (V30): sales documents; every query is scoped by company. */
@Repository
public interface SalesDocumentRepository extends JpaRepository<SalesDocument, Long> {

    Optional<SalesDocument> findByIdAndCompanyId(Long id, Long companyId);

    org.springframework.data.domain.Page<SalesDocument> findByCompanyIdOrderByIdDesc(Long companyId, org.springframework.data.domain.Pageable pageable);
}
