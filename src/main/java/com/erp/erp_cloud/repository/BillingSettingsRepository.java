package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.BillingSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** FE (V29): one row per company, keyed by company_id (always the session's company). */
@Repository
public interface BillingSettingsRepository extends JpaRepository<BillingSettings, Long> {
}
