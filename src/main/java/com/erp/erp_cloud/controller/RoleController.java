package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.security.Perm;
import org.springframework.security.access.prepost.PreAuthorize;
import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.dto.RoleOptionDTO;
import com.erp.erp_cloud.service.UserManagementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/roles")
@RequiredArgsConstructor
@Tag(name = "Roles", description = "Roles selectable for the current company's user-management screen")
// C1 (audit 2026-11-02): user/role administration is administrators only
@PreAuthorize(Perm.USER_ADMIN)
public class RoleController {

    private final UserManagementService userManagementService;
    private final com.erp.erp_cloud.service.RoleProfileService roleProfileService;

    // ── Perfiles (2026-12-07): editor of the company's profiles ─────────

    @GetMapping("/profiles")
    @Operation(summary = "Profiles of the current company", description = "Each role with its permissions, user count and whether it is a locked standard profile.")
    public ResponseEntity<ApiResponse<List<com.erp.erp_cloud.dto.RoleProfileDTO>>> profiles() {
        return ResponseEntity.ok(ApiResponse.success("Profiles retrieved successfully", roleProfileService.list()));
    }

    @GetMapping("/permissions")
    @Operation(summary = "Permission catalog", description = "Every permission a profile can grant.")
    public ResponseEntity<ApiResponse<List<com.erp.erp_cloud.dto.PermissionOptionDTO>>> permissionCatalog() {
        return ResponseEntity.ok(ApiResponse.success("Permissions retrieved successfully", roleProfileService.catalog()));
    }

    @org.springframework.web.bind.annotation.PostMapping("/profiles")
    @Operation(summary = "Create a custom profile", description = "New profile, or a copy of another one (copyFromRoleId).")
    public ResponseEntity<ApiResponse<com.erp.erp_cloud.dto.RoleProfileDTO>> createProfile(
            @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody com.erp.erp_cloud.dto.RoleProfileRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Profile created", roleProfileService.create(request)));
    }

    @org.springframework.web.bind.annotation.PutMapping("/profiles/{id}")
    @Operation(summary = "Edit a custom profile", description = "Standard profiles are locked (ROLE_SYSTEM_LOCKED).")
    public ResponseEntity<ApiResponse<com.erp.erp_cloud.dto.RoleProfileDTO>> updateProfile(
            @org.springframework.web.bind.annotation.PathVariable Long id,
            @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody com.erp.erp_cloud.dto.RoleProfileRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Profile updated", roleProfileService.update(id, request)));
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/profiles/{id}")
    @Operation(summary = "Delete a custom profile", description = "Only when no user holds it (ROLE_IN_USE).")
    public ResponseEntity<ApiResponse<Void>> deleteProfile(@org.springframework.web.bind.annotation.PathVariable Long id) {
        roleProfileService.delete(id);
        return ResponseEntity.ok(ApiResponse.success("Profile deleted", null));
    }

    @GetMapping
    @Operation(summary = "List roles available for the current company", description = "Company-specific roles plus system-wide ones (company = null).")
    public ResponseEntity<ApiResponse<List<RoleOptionDTO>>> list() {
        return ResponseEntity.ok(ApiResponse.success("Roles retrieved successfully", userManagementService.listAvailableRoles()));
    }
}
