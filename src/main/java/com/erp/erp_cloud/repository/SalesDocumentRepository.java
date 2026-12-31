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

    /** Total of the notes of one kind that refer to an invoice, without drafts and without the given document. */
    @org.springframework.data.jpa.repository.Query("""
            SELECT COALESCE(SUM(d.payableAmount), 0) FROM SalesDocument d
            WHERE d.companyId = :companyId AND d.referencedDocumentId = :invoiceId AND d.kind = :kind
              AND d.status <> :draft AND d.id <> :excludeId
            """)
    java.math.BigDecimal sumNotes(@org.springframework.data.repository.query.Param("companyId") Long companyId,
                                  @org.springframework.data.repository.query.Param("invoiceId") Long invoiceId,
                                  @org.springframework.data.repository.query.Param("kind") com.erp.erp_cloud.enums.SalesDocumentKind kind,
                                  @org.springframework.data.repository.query.Param("draft") com.erp.erp_cloud.enums.SalesDocumentStatus draft,
                                  @org.springframework.data.repository.query.Param("excludeId") Long excludeId);
}
