package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.FiscalResponsibility;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/** C7: fiscal responsibility catalog per country (fiscal_responsibilities, V23). */
@Repository
public interface FiscalResponsibilityRepository extends JpaRepository<FiscalResponsibility, Long> {

    List<FiscalResponsibility> findByCountryIso2AndActiveTrueOrderByCode(String countryIso2);
}
