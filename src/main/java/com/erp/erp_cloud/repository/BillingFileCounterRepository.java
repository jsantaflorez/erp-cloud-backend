package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.BillingFileCounter;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BillingFileCounterRepository extends JpaRepository<BillingFileCounter, BillingFileCounter.Key> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM BillingFileCounter c WHERE c.id.companyId = :companyId AND c.id.year = :year")
    Optional<BillingFileCounter> lock(@Param("companyId") Long companyId, @Param("year") Integer year);

    /** Creates the row of the year if missing, without failing when two requests race to create it. */
    @Modifying
    @Query(value = "INSERT IGNORE INTO billing_file_counters (company_id, year, next_value) VALUES (:companyId, :year, 1)",
            nativeQuery = true)
    int createIfMissing(@Param("companyId") Long companyId, @Param("year") Integer year);
}
