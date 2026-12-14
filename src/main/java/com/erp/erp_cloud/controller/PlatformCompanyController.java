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
    private final com.erp.erp_cloud.repository.CompanyRepository companies;
    private final com.erp.erp_cloud.service.CityService cityService;
    private final com.erp.erp_cloud.service.ChartActivationService chartActivation;

    /** Plataforma: every company, for the platform session (which has no company). */
    @org.springframework.web.bind.annotation.GetMapping
    @Operation(summary = "List all companies", description = "Platform view: id, legal name, NIT, identifier and status.")
    public ResponseEntity<ApiResponse<java.util.List<com.erp.erp_cloud.dto.platform.PlatformCompanyDTO>>> list() {
        var data = companies.findAll(org.springframework.data.domain.Sort.by("legalName")).stream()
                .map(c -> new com.erp.erp_cloud.dto.platform.PlatformCompanyDTO(c.getId(), c.getLegalName(),
                        c.getTaxId(), c.getTenantId(), Boolean.TRUE.equals(c.getActive())))
                .toList();
        return ResponseEntity.ok(ApiResponse.success("Companies retrieved", data));
    }

    /** Plataforma: cities for the new-company form (the platform session cannot use /api/v1/cities). */
    @org.springframework.web.bind.annotation.GetMapping("/cities")
    @Operation(summary = "Cities", description = "Same list as /api/v1/cities, for the platform session.")
    public ResponseEntity<ApiResponse<java.util.List<com.erp.erp_cloud.dto.CityResponseDTO>>> cities() {
        return ResponseEntity.ok(ApiResponse.success("Cities retrieved", cityService.listAll()));
    }

    /** Activacion por paquetes (V28): entity types, sectors and modules of a PUC template. */
    @org.springframework.web.bind.annotation.GetMapping("/chart-packages")
    @Operation(summary = "Chart activation packages", description = "Packages of a PUC template for the new-company form (empty = template without packages).")
    public ResponseEntity<ApiResponse<java.util.List<com.erp.erp_cloud.dto.platform.ChartActivationPackageDTO>>> chartPackages(
            @org.springframework.web.bind.annotation.RequestParam com.erp.erp_cloud.enums.ChartTemplateType template) {
        return ResponseEntity.ok(ApiResponse.success("Packages retrieved", chartActivation.listPackages(template)));
    }

    @PostMapping
    @Operation(summary = "Create a company ready to work",
            description = "Company, 5 standard profiles, PUC (optional), basic document types and first administrator, in one transaction.")
    public ResponseEntity<ApiResponse<CompanyProvisioningResultDTO>> create(@Valid @RequestBody CreateCompanyRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Company created", provisioning.create(request)));
    }
}
