package com.erp.erp_cloud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * FE (V29): light product/service catalog for invoicing. No stock, cost or
 * warehouses: tracksInventory stays false (CHECK in the database) until an
 * inventory module designed from scratch exists. SIEWIN's inventory logic is
 * never ported (design, section 3).
 */
@Entity
@Table(name = "products")
@Getter
@Setter
public class Product extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "name", nullable = false, length = 300)
    private String name;

    /** DIAN unit of measure (table 13.3.6); 94 = unidad. */
    @Column(name = "unit_code", nullable = false, length = 10)
    private String unitCode = "94";

    /** Optional standard code (e.g. UNSPSC). */
    @Column(name = "standard_code", length = 50)
    private String standardCode;

    @Column(name = "default_tax_id")
    private Long defaultTaxId;

    @Column(name = "revenue_account_id")
    private Long revenueAccountId;

    @Column(name = "tracks_inventory", nullable = false)
    private boolean tracksInventory = false;

    @Column(name = "active", nullable = false)
    private boolean active = true;
}
