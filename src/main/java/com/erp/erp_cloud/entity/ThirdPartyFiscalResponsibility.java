package com.erp.erp_cloud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** C7 (V23): one RUT responsibility of a third party (third_party_fiscal_responsibilities). */
@Entity
@Table(name = "third_party_fiscal_responsibilities")
@IdClass(ThirdPartyFiscalResponsibility.Key.class)
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ThirdPartyFiscalResponsibility {

    @Id
    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Id
    @Column(name = "third_party_id", nullable = false)
    private Long thirdPartyId;

    @Id
    @Column(name = "responsibility_id", nullable = false)
    private Long responsibilityId;

    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        private Long companyId;
        private Long thirdPartyId;
        private Long responsibilityId;
    }
}
