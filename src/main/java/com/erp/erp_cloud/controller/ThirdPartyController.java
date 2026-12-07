package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.security.Perm;
import org.springframework.security.access.prepost.PreAuthorize;
import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.dto.SiewinThirdPartyImportRequest;
import com.erp.erp_cloud.dto.SiewinThirdPartyImportResultDTO;
import com.erp.erp_cloud.dto.ThirdPartyRequest;
import com.erp.erp_cloud.dto.ThirdPartyResponseDTO;
import com.erp.erp_cloud.enums.IdentificationDocumentType;
import com.erp.erp_cloud.enums.TaxRegime;

import com.erp.erp_cloud.service.SiewinThirdPartyImportService;
import com.erp.erp_cloud.service.ThirdPartyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/third-parties")
@RequiredArgsConstructor
@Tag(name = "Third Parties", description = "Management of fiscal entities including customers, vendors, and employees")
@PreAuthorize(Perm.MASTER_DATA_READ)
public class ThirdPartyController {

    private final ThirdPartyService thirdPartyService;
    private final SiewinThirdPartyImportService siewinThirdPartyImportService;
    private final com.erp.erp_cloud.service.ThirdPartyChildrenService thirdPartyChildrenService;

    /** C7: RUT responsibility catalog for the country of the given city (Colombia when none). */
    @GetMapping("/fiscal-responsibilities")
    @Operation(summary = "Fiscal responsibility catalog", description = "Closed catalog per country (RUT casilla 53 in Colombia).")
    public ResponseEntity<ApiResponse<java.util.List<com.erp.erp_cloud.dto.FiscalResponsibilityDTO>>> fiscalResponsibilities(
            @RequestParam(required = false) Long cityId) {
        return ResponseEntity.ok(new ApiResponse<>("Data retrieved", true, thirdPartyChildrenService.catalogFor(cityId)));
    }


    // V24: creating a third party has its own permission (Digitador creates
    // them from the journal entry without editing existing ones).
    @PreAuthorize(Perm.THIRD_PARTY_CREATE)
    @PostMapping
    @Operation(summary = "Create a new third party", description = "Registers a new entity (Customer, Vendor, or Employee) in the current tenant's database.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Third Party created successfully")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid data or duplicate identification")
    public ResponseEntity<ApiResponse<ThirdPartyResponseDTO>> create(@Valid @RequestBody ThirdPartyRequest request) {
        ThirdPartyResponseDTO created = thirdPartyService.create(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(new ApiResponse<>("Third Party created successfully", true, created));
    }



    @GetMapping
    @Operation(summary = "List/Search third parties", description = "Retrieves a paginated list of third parties.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Page retrieved successfully")
      public ResponseEntity<Page<ThirdPartyResponseDTO>> list(
            @RequestParam(required = false) String search,
            // NEW (2026-11-01, user request): quick filters for Tipo de
            // Persona/Tipo de Documento/Regimen -- see ThirdPartyService.listAll()
            // and ThirdPartyRepository.findByFilters() for why this now
            // filters server-side instead of over just the loaded page.
            @RequestParam(required = false) String personType,
            @RequestParam(required = false) IdentificationDocumentType documentType,
            @RequestParam(required = false) TaxRegime taxRegime,
            @ParameterObject @PageableDefault(size = 10, sort = "documentNumber") Pageable pageable) {
        return ResponseEntity.ok(thirdPartyService.listAll(search, personType, documentType, taxRegime, pageable));
    }



    /**
     * Fase 4 (2026-11-24): server-side search for the third-party
     * selectors. {@code q} = ranked text search (top 50); {@code ids} =
     * resolve the ones already selected on screen (active or not).
     * Wrapped in ApiResponse, unlike list() above.
     */
    @GetMapping("/lookup")
    @Operation(summary = "Third-party lookup for selectors", description = "Ranked search (top 50) or by ids.")
    public ResponseEntity<ApiResponse<java.util.List<ThirdPartyResponseDTO>>> lookup(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) java.util.List<Long> ids,
            @RequestParam(defaultValue = "true") boolean activeOnly,
            @RequestParam(required = false) Integer limit) {
        return ResponseEntity.ok(new ApiResponse<>("Data retrieved", true, thirdPartyService.lookup(q, ids, activeOnly, limit)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get third party by ID", description = "Retrieves the full profile of a specific third party using its internal ID.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Third party found")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Third party not found")
    public ResponseEntity<ApiResponse<ThirdPartyResponseDTO>> getById(@PathVariable Long id) {
        ThirdPartyResponseDTO data = thirdPartyService.findById(id);
        return ResponseEntity.ok(new ApiResponse<>("Third party found", true, data));
    }


    @PreAuthorize(Perm.MASTER_DATA_EDIT)
    @PutMapping("/{id}")
    @Operation(summary = "Update third party info", description = "Updates contact details, fiscal information, or classification of an existing third party.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Third party updated successfully")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Third party not found")
    public ResponseEntity<ApiResponse<ThirdPartyResponseDTO>> update(
            @PathVariable Long id,
            @Valid @RequestBody ThirdPartyRequest request) {
        ThirdPartyResponseDTO updated = thirdPartyService.update(id, request);
        return ResponseEntity.ok(new ApiResponse<>("Third party updated successfully", true, updated));
    }


    /**
     * Deactivate a Third Party (Logical delete).
     */

    @PreAuthorize(Perm.MASTER_DATA_EDIT)
    @PatchMapping("/{id}/deactivate")
    @Operation(summary = "Deactivate third party", description = "Logical deletion: sets the entity status to inactive to prevent use in new transactions.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Third Party deactivated successfully")
    public ResponseEntity<ApiResponse<Void>> deactivate(@PathVariable Long id) {
        thirdPartyService.deactivate(id);
        return ResponseEntity.ok(new ApiResponse<>("Third Party deactivated successfully", true,null));
    }



    // ACTIVATE: Uses the helper constructor (data will be null/hidden)
    @PreAuthorize(Perm.MASTER_DATA_EDIT)
    @PatchMapping("/{id}/activate")
    @Operation(summary = "Activate third party", description = "Restores an inactive third party profile to active status.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Third Party activated successfully")
    public ResponseEntity<ApiResponse<Void>> activate(@PathVariable Long id) {
        thirdPartyService.activate(id);
        return ResponseEntity.ok(new ApiResponse<>("Third Party activated successfully", true,null));
    }


    // NEW (2026-11-01): legacy third-party migration from SIEWIN
    // (t_terceros). See propuesta-importador-terceros-siewin-2026-10-31.md
    // and SiewinThirdPartyImportService's own javadoc for the full design.
    // C1 (audit 2026-11-02) / B2 (2026-11-26): own permission, Administrador profile only (security/Perm)
    @PreAuthorize(Perm.IMPORT_RUN)
    @PostMapping("/import-siewin")
    @Operation(summary = "Import third parties from a legacy SIEWIN export",
            description = "Creates third parties in bulk from a parsed SIEWIN t_terceros export (frontend-parsed JSON rows), validating duplicates, document type, derived person type, and municipality code against the precargada cities catalog in a single fail-fast pass.")
    public ResponseEntity<ApiResponse<SiewinThirdPartyImportResultDTO>> importSiewin(
            @RequestBody SiewinThirdPartyImportRequest request) {
        SiewinThirdPartyImportResultDTO result = siewinThirdPartyImportService.importFromSiewin(request);
        return ResponseEntity.ok(new ApiResponse<>("SIEWIN third parties imported successfully", true, result));
    }


}