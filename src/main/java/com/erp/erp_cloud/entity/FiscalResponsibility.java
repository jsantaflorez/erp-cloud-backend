package com.erp.erp_cloud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

/**
 * C7 (V23): fiscal responsibility catalog (RUT casilla 53 in Colombia), closed
 * PER COUNTRY: another country adds its own rows, no code change. Shared by
 * all companies; read-only from the application.
 */
@Entity
@Immutable
@Table(name = "fiscal_responsibilities")
@Getter
public class FiscalResponsibility {

    @Id
    private Long id;

    @Column(name = "country_iso2", nullable = false, length = 2, columnDefinition = "char(2)")
    private String countryIso2;

    @Column(name = "code", nullable = false, length = 10)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "active", nullable = false)
    private boolean active;
}
