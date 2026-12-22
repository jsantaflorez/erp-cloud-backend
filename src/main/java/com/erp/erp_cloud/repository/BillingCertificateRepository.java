package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.BillingCertificate;
import com.erp.erp_cloud.enums.BillingCertificateStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** FE (V29): signing certificates; every query is scoped by company. */
@Repository
public interface BillingCertificateRepository extends JpaRepository<BillingCertificate, Long> {

    Optional<BillingCertificate> findByIdAndCompanyId(Long id, Long companyId);

    List<BillingCertificate> findByCompanyIdOrderByValidToDesc(Long companyId);

    Optional<BillingCertificate> findFirstByCompanyIdAndStatus(Long companyId, BillingCertificateStatus status);

    /** For expiry alerts (30 and 7 days): ACTIVE certificates of any company expiring before the given moment. */
    List<BillingCertificate> findByStatusAndValidToBefore(BillingCertificateStatus status, LocalDateTime before);
}
