package com.erp.erp_cloud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/** FE (V31): consecutive of files sent to the DIAN per company and year (Anexo 6.5.7). */
@Entity
@Table(name = "billing_file_counters")
@Getter
@Setter
@NoArgsConstructor
public class BillingFileCounter {

    @EmbeddedId
    private Key id;

    @Column(name = "next_value", nullable = false)
    private Long nextValue = 1L;

    public BillingFileCounter(Long companyId, Integer year) {
        this.id = new Key(companyId, year);
    }

    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        @Column(name = "company_id", nullable = false)
        private Long companyId;

        @Column(name = "year", nullable = false)
        private Integer year;

        public Key(Long companyId, Integer year) {
            this.companyId = companyId;
            this.year = year;
        }
    }
}
