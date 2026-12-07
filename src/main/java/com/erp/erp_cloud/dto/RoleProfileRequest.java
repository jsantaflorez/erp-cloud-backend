package com.erp.erp_cloud.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * Perfiles: create (optionally duplicating copyFromRoleId) or edit a custom
 * profile. permissionCodes null on create = copy them from copyFromRoleId.
 */
@Data
public class RoleProfileRequest {

    @NotBlank
    @Size(max = 100)
    private String name;

    private List<String> permissionCodes;

    private Long copyFromRoleId;
}
