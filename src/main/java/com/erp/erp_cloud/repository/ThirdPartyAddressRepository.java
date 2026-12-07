package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.ThirdPartyAddress;
import com.erp.erp_cloud.enums.ThirdPartyAddressType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** C7: addresses of the third parties (third_party_addresses, V23). */
@Repository
public interface ThirdPartyAddressRepository extends JpaRepository<ThirdPartyAddress, Long> {

    List<ThirdPartyAddress> findByCompanyIdAndThirdPartyIdOrderByAddressType(Long companyId, Long thirdPartyId);

    Optional<ThirdPartyAddress> findByCompanyIdAndThirdPartyIdAndAddressType(
            Long companyId, Long thirdPartyId, ThirdPartyAddressType addressType);
}
