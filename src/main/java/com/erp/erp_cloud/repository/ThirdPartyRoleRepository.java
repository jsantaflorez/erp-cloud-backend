package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.entity.ThirdPartyRoleAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/** C7: roles of the third parties (third_party_roles, V23). */
@Repository
public interface ThirdPartyRoleRepository
        extends JpaRepository<ThirdPartyRoleAssignment, ThirdPartyRoleAssignment.Key> {

    List<ThirdPartyRoleAssignment> findByCompanyIdAndThirdPartyId(Long companyId, Long thirdPartyId);

    List<ThirdPartyRoleAssignment> findByCompanyIdAndThirdPartyIdIn(Long companyId, Collection<Long> thirdPartyIds);

    @Modifying
    @Query("DELETE FROM ThirdPartyRoleAssignment r WHERE r.companyId = :companyId AND r.thirdPartyId = :thirdPartyId")
    void deleteAllOf(@Param("companyId") Long companyId, @Param("thirdPartyId") Long thirdPartyId);
}
