package com.erp.erp_cloud.service;

import com.erp.erp_cloud.audit.AuditAction;
import com.erp.erp_cloud.audit.AuditEntity;
import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.dto.CostCenterRequest;
import com.erp.erp_cloud.dto.CostCenterResponseDTO;
import com.erp.erp_cloud.entity.CostCenter;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.CostCenterRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CostCenterService extends TenantAwareService {

    private static final Logger log = LoggerFactory.getLogger(CostCenterService.class);

    private final CostCenterRepository repository;
    private final CompanyRepository companyRepository;

    /**
     * Retrieves all cost centers for the current company context.
     * Returns a list of DTOs to avoid circular reference issues.
     */
    @Transactional(readOnly = true)
    public List<CostCenterResponseDTO> listAll() {
        Long companyId = currentTenantId();

        log.debug("Listing all cost centers for company ID: {}", companyId);

        // ADAPTED: Uses primitive Long ID query method
        return repository.findByCompanyIdOrderByCodeAsc(companyId)
                .stream()
                .map(this::mapToResponseDTO)
                .toList();
    }

    /**
     * Creates a new cost center after validating state consistency.
     */
    @Transactional
    public CostCenterResponseDTO create(CostCenterRequest request) {
        Long companyId = currentTenantId();

        log.debug("Creating cost center with code: {} for company ID: {}", request.getCode(), companyId);

        validateActiveStatus(request, true);

        CostCenter costCenter = new CostCenter();

        // FIX: this was commented out — company_id was always NULL on insert.
        // getReferenceById(...) gives a lazy proxy without hitting the DB
        // (same pattern DocumentTypeService/ChartOfAccountsService use via
        // Company relations elsewhere).
        costCenter.setCompany(companyRepository.getReferenceById(companyId));

        CostCenterResponseDTO response = mapAndSave(request, costCenter, companyId);

        log.info("Cost center created successfully with id: {}", response.getId());
        audit(AuditEvent.of(AuditAction.CREATE, AuditEntity.COST_CENTER, response.getId(),
                response.getCode() + " " + response.getName()).withAfter(response));

        return response;
    }


    /**
     * Updates an existing cost center and ensures it remains consistent.
     */
    @Transactional
    public CostCenterResponseDTO update(Long id, CostCenterRequest request) {
        Long companyId = currentTenantId();
        log.debug("Updating cost center id: {} for company ID: {}", id, companyId);

        CostCenter costCenter = findEntityById(id, companyId);
        CostCenterResponseDTO beforeEdit = mapToResponseDTO(costCenter);

        // Prevent setting allowsMovement to true if the center is inactive
        validateActiveStatus(request, costCenter.isActive());

        CostCenterResponseDTO response = mapAndSave(request, costCenter, companyId);

        log.info("Cost center {} updated successfully", id);
        audit(AuditEvent.of(AuditAction.UPDATE, AuditEntity.COST_CENTER, response.getId(),
                response.getCode() + " " + response.getName()).withBefore(beforeEdit).withAfter(response));

        return response;
    }

    /**
     * Soft-deletes a cost center by deactivating it.
     * Also disables movement to maintain financial integrity.
     */
    @Transactional
    public void deactivate(Long id) {
        Long companyId = currentTenantId();
        log.debug("Deactivating cost center id: {} for company ID: {}", id, companyId);

        CostCenter costCenter = findEntityById(id, companyId);

        // Hierarchy rule: Do not deactivate if active children exist
        boolean hasActiveChildren = repository.existsByParentAndActiveTrue(costCenter);
        if (hasActiveChildren) {
            throw new InvalidOperationException(
                    "Cannot deactivate: This Cost Center has active sub-centers."
            );
        }

        // Logic consistency: Inactive centers cannot receive new transactions
        costCenter.setActive(false);
        costCenter.setAllowsMovement(false);

        repository.save(costCenter);

        log.info("Cost center {} deactivated successfully", id);
        audit(AuditEvent.of(AuditAction.DEACTIVATE, AuditEntity.COST_CENTER, costCenter.getId(),
                costCenter.getCode() + " " + costCenter.getName()));
    }

    @Transactional
    public void activate(Long id) {
        Long companyId = currentTenantId();
        log.debug("Activating cost center id: {} for company ID: {}", id, companyId);

        CostCenter costCenter = findEntityById(id, companyId);
        costCenter.setActive(true);
        repository.save(costCenter);
        audit(AuditEvent.of(AuditAction.ACTIVATE, AuditEntity.COST_CENTER, costCenter.getId(),
                costCenter.getCode() + " " + costCenter.getName()));

        log.info("Cost center {} activated successfully", id);
    }

    /**
     * Gets root-level cost centers.
     * Used for the first level of the tree view.
     */
    @Transactional(readOnly = true)
    public List<CostCenterResponseDTO> getRoots() {
        Long companyId = currentTenantId();

        log.debug("Listing root cost centers for company ID: {}", companyId);

        // ADAPTED: Uses primitive Long ID query method
        return repository.findByCompanyIdAndParentIsNull(companyId)
                .stream()
                .map(this::mapToResponseDTO)
                .toList();
    }

    /**
     * Retrieves only centers that allow accounting movements.
     * Crucial for the Journal Entry dropdowns.
     */
    @Transactional(readOnly = true)
    public List<CostCenterResponseDTO> getMovementAccounts() {
        Long companyId = currentTenantId();

        log.debug("Listing cost centers that allow movements for company ID: {}", companyId);

        // ADAPTED: Uses primitive Long ID query method
        return repository.findByCompanyIdAndAllowsMovementTrue(companyId)
                .stream()
                .map(this::mapToResponseDTO)
                .toList();
    }

    /**
     * Retrieves children of a specific parent.
     * Used for expanding nodes in a tree view.
     */
    @Transactional(readOnly = true)
    public List<CostCenterResponseDTO> getChildren(Long parentId) {
        Long companyId = currentTenantId();
        log.debug("Listing children cost centers for parent id: {} | tenant: {}", parentId, companyId);

        // SECURITY (audit 2026-11-02, C3): scoped by tenant. The previous
        // unscoped findByParentId(parentId) leaked other companies' centers.
        return repository.findByCompanyIdAndParentId(companyId, parentId)
                .stream()
                .map(this::mapToResponseDTO)
                .toList();
    }

    // --- Private Helper Methods ---

    /**
     * Ensures that 'allowsMovement' cannot be true if the record is 'inactive'.
     */
    // 2026-12-04: the state that counts is the center's own (a new one is
    // active), never the form's "active": activate()/deactivate() change it.
    private void validateActiveStatus(CostCenterRequest request, boolean centerActive) {
        if (request.isAllowsMovement() && !centerActive) {
            throw new InvalidOperationException(
                    "Consistency error: Cannot allow movements on an inactive Cost Center."
            );
        }
    }

    /**
     * Maps the DTO to the Entity and handles level/parent logic.
     */
    private CostCenterResponseDTO mapAndSave(CostCenterRequest request, CostCenter costCenter, Long companyId) {

        // --- VALIDATION 1: Parent Hierarchy Rule ---
        // A Cost Center marked as 'allowsMovement' (operational) cannot have sub-centers.
        if (request.getParentId() != null) {

            // NEW: Prevent self-referencing (only relevant on update -- a new
            // cost center has no id yet, so it can never equal its own parentId).
            if (costCenter.getId() != null && costCenter.getId().equals(request.getParentId())) {
                throw new InvalidOperationException(
                        "A cost center cannot be its own parent.", "SELF_PARENT_NOT_ALLOWED");
            }

            // ADAPTED: Fetches the parent and strict filters by the primitive companyId context
            CostCenter parent = repository.findById(request.getParentId())
                    .filter(p -> p.getCompany().getId().equals(companyId))
                    .orElseThrow(() -> new ResourceNotFoundException("CostCenter (parent)", request.getParentId()));

            // NEW: Prevent circular references -- moving a center under one of
            // its own descendants would create a loop when walking the tree.
            // Mirrors ChartOfAccountService.isDescendant().
            if (costCenter.getId() != null && isDescendant(costCenter.getId(), parent)) {
                throw new InvalidOperationException(
                        "Circular reference detected -- cannot move cost center under one of its descendants.",
                        "CIRCULAR_REFERENCE"
                );
            }

            if (parent.isAllowsMovement()) {
                log.warn("Hierarchy violation: Parent center {} is an operational node", parent.getId());
                throw new InvalidOperationException(
                        "Cannot add sub-center: The parent center is marked to allow movements.",
                        "PARENT_ALLOWS_MOVEMENT"
                );

            }
            costCenter.setParent(parent);
            costCenter.setLevel(parent.getLevel() + 1);
        } else {
            costCenter.setParent(null);
            costCenter.setLevel(1);
        }

        // --- VALIDATION 2: Downward Consistency Rule ---
        // If an existing center is being updated to 'allowsMovement', it must not have children.
        if (request.isAllowsMovement() && costCenter.getId() != null) {
            // We use the primary key (ID) to verify if this center already has children
            if (repository.existsByParentId(costCenter.getId())) {
                log.warn("Consistency violation: Center ID {} has children", costCenter.getId());
                throw new InvalidOperationException(
                        "This center has sub-centers and cannot be marked to allow movements.",
                        "HAS_CHILDREN_CANNOT_POST"
                );
            }
        }

        // Map remaining fields from request to entity
        costCenter.setCode(request.getCode());
        costCenter.setName(request.getName());
        costCenter.setAllowsMovement(request.isAllowsMovement());
        if (costCenter.getId() == null) {
            costCenter.setActive(true);
        }

        CostCenter saved = repository.save(costCenter);
        return mapToResponseDTO(saved);
    }

    private CostCenterResponseDTO mapToResponseDTO(CostCenter entity) {
        if (entity == null) return null;

        CostCenterResponseDTO dto = new CostCenterResponseDTO();
        dto.setId(entity.getId());
        dto.setCode(entity.getCode());
        dto.setName(entity.getName());
        dto.setLevel(entity.getLevel());
        dto.setActive(entity.isActive());
        dto.setAllowsMovement(entity.isAllowsMovement());
        dto.setParentId(entity.getParent() != null ? entity.getParent().getId() : null);
        return dto;
    }

    /**
     * Detects circular references in the cost center hierarchy.
     * Traverses upward from the candidate parent to check if costCenterId appears
     * among its ancestors -- mirrors ChartOfAccountService.isDescendant().
     */
    private boolean isDescendant(Long costCenterId, CostCenter candidateParent) {
        CostCenter current = candidateParent;
        while (current != null) {
            if (costCenterId.equals(current.getId())) {
                log.warn("Circular reference detected | costCenterId: {} | candidateParent: {}",
                        costCenterId, candidateParent.getId());
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    private CostCenter findEntityById(Long id, Long companyId) {
        log.debug("Finding cost center by id: {} for company ID: {}", id, companyId);

        // ADAPTED: Filter strict isolation by current primitive tenant ID
        return repository.findById(id)
                .filter(cc -> cc.getCompany().getId().equals(companyId))
                .orElseThrow(() -> new ResourceNotFoundException("CostCenter", id));
    }
}