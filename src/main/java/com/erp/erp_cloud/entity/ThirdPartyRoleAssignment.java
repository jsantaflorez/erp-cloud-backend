package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.ThirdPartyRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** C7 (V23): one role of a third party (third_party_roles). Plain ids, like the other child tables. */
@Entity
@Table(name = "third_party_roles")
@IdClass(ThirdPartyRoleAssignment.Key.class)
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ThirdPartyRoleAssignment {

    @Id
    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Id
    @Column(name = "third_party_id", nullable = false)
    private Long thirdPartyId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private ThirdPartyRole role;

    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        private Long companyId;
        private Long thirdPartyId;
        private ThirdPartyRole role;
    }
}
