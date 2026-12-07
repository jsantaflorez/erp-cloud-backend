package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.ThirdPartyFiscalResponsibility;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/** C7: RUT responsibilities of the third parties (third_party_fiscal_responsibilities, V23). */
@Repository
public interface ThirdPartyFiscalResponsibilityRepository
        extends JpaRepository<ThirdPartyFiscalResponsibility, ThirdPartyFiscalResponsibility.Key> {

    List<ThirdPartyFiscalResponsibility> findByCompanyIdAndThirdPartyId(Long companyId, Long thirdPartyId);

    @Modifying
    @Query("DELETE FROM ThirdPartyFiscalResponsibility r WHERE r.companyId = :companyId AND r.thirdPartyId = :thirdPartyId")
    void deleteAllOf(@Param("companyId") Long companyId, @Param("thirdPartyId") Long thirdPartyId);
}
