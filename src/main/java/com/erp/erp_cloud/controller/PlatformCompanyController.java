package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.dto.platform.CompanyProvisioningResultDTO;
import com.erp.erp_cloud.dto.platform.CreateCompanyRequest;
import com.erp.erp_cloud.security.Perm;
import com.erp.erp_cloud.service.CompanyProvisioningService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Alta de empresas (2026-12-07): platform operations, only for the platform administrator (V26). */
@RestController
@RequestMapping("/api/v1/platform/companies")
@RequiredArgsConstructor
@Tag(name = "Platform", description = "Company provisioning (platform administrator only)")
@PreAuthorize(Perm.PLATFORM_ADMIN)
public class PlatformCompanyController {

    private final CompanyProvisioningService provisioning;

    @PostMapping
    @Operation(summary = "Create a company ready to work",
            description = "Company, 5 standard profiles, PUC (optional), basic document types and first administrator, in one transaction.")
    public ResponseEntity<ApiResponse<CompanyProvisioningResultDTO>> create(@Valid @RequestBody CreateCompanyRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Company created", provisioning.create(request)));
    }
}
