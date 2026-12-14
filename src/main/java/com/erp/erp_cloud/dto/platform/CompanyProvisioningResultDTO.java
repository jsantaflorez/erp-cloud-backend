package com.erp.erp_cloud.dto.platform;

import java.util.List;

/** Alta de empresas: what was created for the new company. */
public record CompanyProvisioningResultDTO(
        Long companyId,
        String tenantId,
        String legalName,
        List<String> profiles,
        int accountsImported,
        Integer accountsActive,
        List<String> documentTypes,
        String adminEmail,
        boolean adminCreated
) {}
