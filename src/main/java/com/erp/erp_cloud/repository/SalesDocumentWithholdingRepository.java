package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.SalesDocumentWithholding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/** FE (V30): informative withholdings of a sales document. */
@Repository
public interface SalesDocumentWithholdingRepository extends JpaRepository<SalesDocumentWithholding, Long> {

    List<SalesDocumentWithholding> findByCompanyIdAndDocumentId(Long companyId, Long documentId);
}
