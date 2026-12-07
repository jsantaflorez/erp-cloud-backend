package com.erp.erp_cloud.dto.platform;

/** Plataforma: one company in the platform list. */
public record PlatformCompanyDTO(Long id, String legalName, String taxId, String tenantId, boolean active) {}
