package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.SalesDocumentLineTax;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/** FE (V30): taxes of the lines of a sales document. */
@Repository
public interface SalesDocumentLineTaxRepository extends JpaRepository<SalesDocumentLineTax, Long> {

    List<SalesDocumentLineTax> findByCompanyIdAndLineIdIn(Long companyId, Collection<Long> lineIds);
}
