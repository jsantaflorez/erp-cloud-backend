package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.SalesDocumentLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/** FE (V30): lines of a sales document. */
@Repository
public interface SalesDocumentLineRepository extends JpaRepository<SalesDocumentLine, Long> {

    List<SalesDocumentLine> findByCompanyIdAndDocumentIdOrderByLineNoAsc(Long companyId, Long documentId);
}
