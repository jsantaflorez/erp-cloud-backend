package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.ExchangeRate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

/** C4: exchange rates per company. */
@Repository
public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, Long> {

    Optional<ExchangeRate> findByCompanyIdAndCurrencyAndRateDate(Long companyId, String currency, LocalDate rateDate);

    /** The latest rate on or before a date (weekends and holidays reuse the last one). */
    Optional<ExchangeRate> findFirstByCompanyIdAndCurrencyAndRateDateLessThanEqualOrderByRateDateDesc(
            Long companyId, String currency, LocalDate date);
}
