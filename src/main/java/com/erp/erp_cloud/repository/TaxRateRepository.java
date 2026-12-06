package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.TaxRate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/** C5: rate versions of the taxes (tax_rates, V21). */
@Repository
public interface TaxRateRepository extends JpaRepository<TaxRate, Long> {

    /** History of one tax, newest first. */
    List<TaxRate> findByCompanyIdAndTaxIdOrderByValidFromDesc(Long companyId, Long taxId);
}
