package com.erp.erp_cloud.dto.platform;

/**
 * Activacion de cuentas por paquetes (V28): one package the platform
 * administrator can choose in the new-company form.
 * kind: BASE (always applied, not shown as a choice), ENTITY (exactly one),
 * SECTOR (one or more), MODULE (optional).
 */
public record ChartActivationPackageDTO(String code, String kind, String name, int displayOrder) {}
