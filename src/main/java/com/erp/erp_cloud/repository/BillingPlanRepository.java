package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.BillingPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/** FE (V29): platform plans. */
@Repository
public interface BillingPlanRepository extends JpaRepository<BillingPlan, String> {

    List<BillingPlan> findByActiveTrueOrderByMonthlyDocsLimitAsc();
}
