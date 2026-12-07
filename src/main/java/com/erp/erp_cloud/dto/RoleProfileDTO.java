package com.erp.erp_cloud.dto;

import java.util.List;

/**
 * Perfiles (2026-12-07): one role of the company for the profile editor --
 * systemRole = standard profile (locked, can only be duplicated), userCount =
 * users of this company that hold it.
 */
public record RoleProfileDTO(
        Long id,
        String name,
        String code,
        boolean systemRole,
        long userCount,
        List<String> permissionCodes
) {}
