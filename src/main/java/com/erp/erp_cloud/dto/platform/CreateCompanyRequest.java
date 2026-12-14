package com.erp.erp_cloud.dto.platform;

import com.erp.erp_cloud.enums.ChartTemplateType;
import com.erp.erp_cloud.enums.TaxRegime;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Alta de empresas (2026-12-07): everything a new company needs to operate.
 * tenantId empty = derived from the legal name. chartTemplate null = no PUC
 * imported (the company imports it later from Plan de Cuentas). The first
 * administrator may be an existing user (only adminEmail) or a new one
 * (adminFirstName, adminLastName, adminPassword).
 *
 * Activacion por paquetes (2026-12-12, V28): with a template that has
 * packages (COMERCIAL), entityType (one ENTITY package) and at least one
 * SECTOR package are required; modules are optional. Ignored without a
 * template.
 */
public record CreateCompanyRequest(
        @NotBlank @Size(max = 150) String legalName,
        @NotBlank @Size(max = 20) String taxId,
        @NotNull TaxRegime taxRegime,
        @NotNull Long cityId,
        @NotBlank @Email @Size(max = 100) String email,
        @Size(max = 50) String tenantId,
        ChartTemplateType chartTemplate,
        @NotBlank @Email String adminEmail,
        String adminFirstName,
        String adminLastName,
        String adminPassword,
        String entityType,
        List<String> sectors,
        List<String> modules
) {}
