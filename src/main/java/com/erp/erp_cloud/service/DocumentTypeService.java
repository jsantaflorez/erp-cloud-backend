package com.erp.erp_cloud.service;

import com.erp.erp_cloud.audit.AuditAction;
import com.erp.erp_cloud.audit.AuditEntity;
import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.dto.DocumentTypeRequest;
import com.erp.erp_cloud.dto.DocumentTypeResponseDTO;
import com.erp.erp_cloud.entity.DocumentType;
import com.erp.erp_cloud.enums.DocumentTypeSystemKind;
import com.erp.erp_cloud.exception.DuplicateResourceException;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.ChartOfAccountsRepository;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.DocumentTypeRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DocumentTypeService extends TenantAwareService {

    private static final Logger log = LoggerFactory.getLogger(DocumentTypeService.class);

    // NEW (2026-10-03): fixed code for the auto-created year-end closing
    // document type (Cierre de Año). See findOrCreateClosingDocumentType.
    // Made PUBLIC (2026-10-12) so JournalEntryService.update() can check
    // against it too, instead of duplicating the literal "CIERRE" string
    // -- a closing entry must never be editable by hand (see its guard).
    public static final String CLOSING_DOC_TYPE_CODE = "CIERRE";

    // NEW (2026-11-12): fixed code for the auto-created opening-balance
    // document type, used by the SIEWIN balances migration importer
    // (SiewinBalanceImportService) to post a company's Dec-31 opening
    // snapshot as a real journal entry. Same reserved-type pattern as
    // CLOSING_DOC_TYPE_CODE above: never selectable by hand (see the
    // create()/update() guards in JournalEntryService), and the entry
    // itself is written directly against the repository, bypassing the
    // normal create() validations -- same reasoning as
    // AccountingPeriodService.buildAndSaveClosingEntry() for CIERRE.
    public static final String OPENING_DOC_TYPE_CODE = "APERTURA";

    // Bloque A fase 3 (2026-11-24, decision 3 del usuario): reserved type of
    // the reverse entries created when a document is annulled (ANU-1,
    // ANU-2...). Same reserved pattern as CIERRE/APERTURA: never selectable
    // by hand; JournalEntryService.annul() is the only one that uses it.
    public static final String REVERSAL_DOC_TYPE_CODE = "ANULACION";

    private final DocumentTypeRepository repository;
    private final ChartOfAccountsRepository accountRepository;
    private final CompanyRepository companyRepository;

    // =====================================================
    // CREATE
    // =====================================================


    @Transactional
    public DocumentTypeResponseDTO create(DocumentTypeRequest request) {
        Long companyId = currentTenantId();
        rejectReservedCode(request.getCode());
        // ADAPTED: Strict tenant uniqueness check using primitive ID
        if (repository.existsByCompanyIdAndCode(companyId, request.getCode())) {
            throw new DuplicateResourceException("DocumentType", "code", request.getCode());
        }

        DocumentType entity = new DocumentType();

        // FIX: Assign lazy proxy to set company_id FK before saving
        entity.setCompany(companyRepository.getReferenceById(companyId));

        entity.setActive(true);
        // Honor an explicit initial consecutive from the request (validated
        // non-negative at the DTO level via @Min(0)); default to 0 when the
        // client omits it, same as before.
        entity.setCurrentConsecutive(
                request.getCurrentConsecutive() != null ? request.getCurrentConsecutive() : 0L);

        mapRequestToEntity(entity, request, companyId);

        DocumentType saved = repository.save(entity);
        DocumentTypeResponseDTO created = mapToResponseDTO(saved);
        audit(AuditEvent.of(AuditAction.CREATE, AuditEntity.DOCUMENT_TYPE, saved.getId(),
                saved.getCode() + " " + saved.getName()).withAfter(created));
        return created;
    }

    // =====================================================
    // UPDATE
    // =====================================================
    @Transactional
    public DocumentTypeResponseDTO update(Long id, DocumentTypeRequest request) {
        Long companyId = currentTenantId();
        DocumentType existing = findById(id);

        // C1 (2026-12-03, F1-08): a system type keeps its code (the screens
        // and reports still show it), and no user type may take a reserved one.
        if (existing.getSystemKind() != null) {
            if (!existing.getCode().equals(request.getCode())) {
                throw new InvalidOperationException(
                        "The code of a system document type cannot be changed.",
                        "SYSTEM_DOCUMENT_TYPE_CODE_LOCKED");
            }
        } else {
            rejectReservedCode(request.getCode());
        }

        // ADAPTED: Validates uniqueness against primitive tenant scope if the code is changing
        if (!existing.getCode().equals(request.getCode()) &&
                repository.existsByCompanyIdAndCode(companyId, request.getCode())) {
            throw new DuplicateResourceException("DocumentType", "code", request.getCode());
        }

        DocumentTypeResponseDTO beforeEdit = mapToResponseDTO(existing);
        mapRequestToEntity(existing, request, companyId);
        DocumentType saved = repository.save(existing);
        DocumentTypeResponseDTO afterEdit = mapToResponseDTO(saved);
        audit(AuditEvent.of(AuditAction.UPDATE, AuditEntity.DOCUMENT_TYPE, saved.getId(),
                saved.getCode() + " " + saved.getName()).withBefore(beforeEdit).withAfter(afterEdit));
        return afterEdit;
    }

    /**
     * C1 (2026-12-03, F1-08): CIERRE, APERTURA and ANULACION belong to the
     * system. Before, a user type with one of these codes created first was
     * silently reused as the system's own closing/opening/reversal type.
     */
    private static void rejectReservedCode(String code) {
        if (DocumentTypeSystemKind.isReservedCode(code)) {
            throw new InvalidOperationException(
                    "This code is reserved for a document type the system creates automatically.",
                    "DOCUMENT_TYPE_CODE_RESERVED");
        }
    }

    @Transactional(readOnly = true)
    public List<DocumentTypeResponseDTO> listAll(boolean includeInactive) {
        Long companyId = currentTenantId();
        log.debug("Listing document types (includeInactive={}) for company ID: {}", includeInactive, companyId);

        return (includeInactive
                        ? repository.findByCompanyIdOrderByCodeAsc(companyId)
                        : repository.findByCompanyIdAndActiveTrue(companyId))
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    /**
     * Internal helper for other services that need the actual Entity.
     * Enforces context-level tenant isolation.
     */
    @Transactional(readOnly = true)
    public DocumentType findById(Long id) {
        Long companyId = currentTenantId();
        log.debug("Finding document type by id: {} for company ID: {}", id, companyId);

        return repository.findById(id)
                .filter(dt -> dt.getCompany().getId().equals(companyId))
                .orElseThrow(() -> new ResourceNotFoundException("DocumentType", id));
    }

    /**
     * Returns DTO for the Controller.
     */
    @Transactional(readOnly = true)
    public DocumentTypeResponseDTO findByIdDto(Long id) {
        return mapToResponseDTO(findById(id));
    }

    /**
     * Increments the consecutive and returns the next number.
     * Note: In a high-traffic production environment, we use
     * a Pessimistic Lock to prevent duplicate numbers.
     */
    @Transactional
    public Long getNextConsecutive(Long id) {
        Long companyId = currentTenantId();
        log.debug("Getting next consecutive for document type id: {} under company ID: {}", id, companyId);

        // FIX (2026-11-24): increment in the database, not on the entity.
        // The old findByIdWithLock() + setCurrentConsecutive() read a STALE
        // value whenever the DocumentType was already loaded in this
        // transaction (create() always loads it first), so two documents of
        // the same type saved at once got the same number -- see
        // DocumentTypeRepository.incrementConsecutive(). The UPDATE locks the
        // row until commit (same serialization as before) and the follow-up
        // SELECT sees this transaction's own increment.
        if (repository.incrementConsecutive(id, companyId) == 0) {
            throw new ResourceNotFoundException("DocumentType", id);
        }
        Long next = repository.findCurrentConsecutive(id, companyId);

        log.info("Next consecutive for document type {}: {}", id, next);
        return next;
    }

    @Transactional
    public void deactivate(Long id) {
        log.debug("Deactivating document type id: {}", id);

        DocumentType entity = findById(id);
        entity.setActive(false);
        repository.save(entity);
        audit(AuditEvent.of(AuditAction.DEACTIVATE, AuditEntity.DOCUMENT_TYPE, entity.getId(),
                entity.getCode() + " " + entity.getName()));

        log.info("Document type {} deactivated successfully", id);
    }

    @Transactional
    public void activate(Long id) {
        log.debug("Activating document type id: {}", id);

        DocumentType entity = findById(id);
        entity.setActive(true);
        repository.save(entity);
        audit(AuditEvent.of(AuditAction.ACTIVATE, AuditEntity.DOCUMENT_TYPE, entity.getId(),
                entity.getCode() + " " + entity.getName()));

        log.info("Document type {} activated successfully", id);
    }

    @Transactional
    public void resetConsecutive(Long id, Long newConsecutive) {
        log.debug("Resetting consecutive for document type id: {} to: {}", id, newConsecutive);

        DocumentType existing = findById(id);


        // En resetConsecutive(...):
        if (newConsecutive < existing.getCurrentConsecutive()) {
            throw new InvalidOperationException(
                    String.format("Cannot assign a lower consecutive. Current: %d, Requested: %d",
                            existing.getCurrentConsecutive(), newConsecutive),
                    "CONSECUTIVE_CANNOT_DECREASE"
            );
        }


        Long previousConsecutive = existing.getCurrentConsecutive();
        existing.setCurrentConsecutive(newConsecutive);
        repository.save(existing);
        audit(AuditEvent.of(AuditAction.UPDATE, AuditEntity.DOCUMENT_TYPE, existing.getId(),
                        existing.getCode() + " " + existing.getName())
                .withSummary("Ajuste de consecutivo")
                .withBefore(java.util.Map.of("currentConsecutive", previousConsecutive))
                .withAfter(java.util.Map.of("currentConsecutive", newConsecutive)));

        log.info("Consecutive reset successfully for document type {}", id);
    }

    // =====================================================
    // YEAR-END CLOSING (2026-10-03)
    // =====================================================

    /**
     * Finds the company's "CIERRE" (year-end closing) DocumentType,
     * creating it on first use. The user explicitly chose auto-creation
     * (2026-10-03) over forcing every company to remember to set this up
     * by hand in Tipos de Documento -- AccountingPeriodService calls this
     * every time a year is closed, so the type exists before the very
     * first closing entry is ever posted.
     */
    @Transactional
    public DocumentType findOrCreateClosingDocumentType(Long companyId) {
        return repository.findByCompanyIdAndSystemKind(companyId, DocumentTypeSystemKind.CLOSING)
                .orElseGet(() -> {
                    DocumentType entity = new DocumentType();
                    entity.setCompany(companyRepository.getReferenceById(companyId));
                    entity.setCode(CLOSING_DOC_TYPE_CODE);
                    entity.setSystemKind(DocumentTypeSystemKind.CLOSING);
                    entity.setName("Cierre de Año Fiscal");
                    entity.setPrefix("CIERRE");
                    entity.setCurrentConsecutive(0L);
                    entity.setActive(true);
                    entity.setAccounting(true);
                    log.info("Auto-creating 'CIERRE' document type for company ID: {}", companyId);
                    return repository.save(entity);
                });
    }

    // NEW (2026-11-12): same pattern as findOrCreateClosingDocumentType,
    // for the opening-balance ("APERTURA") document type used by the
    // SIEWIN balances migration importer.
    public DocumentType findOrCreateOpeningDocumentType(Long companyId) {
        return repository.findByCompanyIdAndSystemKind(companyId, DocumentTypeSystemKind.OPENING)
                .orElseGet(() -> {
                    DocumentType entity = new DocumentType();
                    entity.setCompany(companyRepository.getReferenceById(companyId));
                    entity.setCode(OPENING_DOC_TYPE_CODE);
                    entity.setSystemKind(DocumentTypeSystemKind.OPENING);
                    entity.setName("Apertura de Saldos (Migración)");
                    entity.setPrefix("APERTURA");
                    entity.setCurrentConsecutive(0L);
                    entity.setActive(true);
                    entity.setAccounting(true);
                    log.info("Auto-creating 'APERTURA' document type for company ID: {}", companyId);
                    return repository.save(entity);
                });
    }

    // Bloque A fase 3 (2026-11-24): same pattern, for the ANULACION type.
    public DocumentType findOrCreateReversalDocumentType(Long companyId) {
        return repository.findByCompanyIdAndSystemKind(companyId, DocumentTypeSystemKind.REVERSAL)
                .orElseGet(() -> {
                    DocumentType entity = new DocumentType();
                    entity.setCompany(companyRepository.getReferenceById(companyId));
                    entity.setCode(REVERSAL_DOC_TYPE_CODE);
                    entity.setSystemKind(DocumentTypeSystemKind.REVERSAL);
                    entity.setName("Anulación de Documentos (Reverso)");
                    entity.setPrefix("ANU");
                    entity.setCurrentConsecutive(0L);
                    entity.setActive(true);
                    entity.setAccounting(true);
                    log.info("Auto-creating 'ANULACION' document type for company ID: {}", companyId);
                    return repository.save(entity);
                });
    }

    // =====================================================
    // SEARCH
    // =====================================================
    @Transactional(readOnly = true)
    public List<DocumentTypeResponseDTO> searchByName(String name) {
        Long companyId = currentTenantId();
        log.debug("Searching document types by name: {} for company ID: {}", name, companyId);

        // ADAPTED: Uses optimized primitive long lookup
        return repository.findByCompanyIdAndNameContainingIgnoreCase(companyId, name)
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    // --- MAPPING HELPERS ---

    private void updateEntityFromRequest(DocumentType entity, DocumentTypeRequest request) {
        entity.setCode(request.getCode());
        entity.setName(request.getName());
        entity.setPrefix(request.getPrefix());
        entity.setAccounting(request.getIsAccounting());
        entity.setLegalResolution(request.getLegalResolution());
    }

    private void mapRequestToEntity(DocumentType entity, DocumentTypeRequest request, Long companyId) {
        entity.setCode(request.getCode());
        entity.setName(request.getName());
        entity.setPrefix(request.getPrefix());
        entity.setAccounting(request.getIsAccounting()); // Aligning to accounting logic rules
        entity.setLegalResolution(request.getLegalResolution());

        // Handle the default account logic
        if (request.getDefaultAccountId() != null) {
            var account = accountRepository.findById(request.getDefaultAccountId())
                    .filter(a -> a.getCompany().getId().equals(companyId))
                    .orElseThrow(() -> new ResourceNotFoundException("Account", request.getDefaultAccountId()));
            entity.setDefaultAccount(account);
        } else {
            entity.setDefaultAccount(null);
        }
    }

    private DocumentTypeResponseDTO mapToResponseDTO(DocumentType entity) {
        if (entity == null) return null;

        DocumentTypeResponseDTO dto = new DocumentTypeResponseDTO();
        dto.setId(entity.getId());
        dto.setCode(entity.getCode());
        dto.setName(entity.getName());
        dto.setPrefix(entity.getPrefix());
        dto.setCurrentConsecutive(entity.getCurrentConsecutive());
        dto.setLegalResolution(entity.getLegalResolution());
        dto.setAccounting(entity.isAccounting());
        dto.setActive(entity.isActive());

        if (entity.getDefaultAccount() != null) {
            dto.setDefaultAccountId(entity.getDefaultAccount().getId());
            dto.setDefaultAccountCode(entity.getDefaultAccount().getCode());
            dto.setDefaultAccountName(entity.getDefaultAccount().getName());
        }

        dto.setFullDescription(entity.getCode() + " - " + entity.getName());

        Long next = (entity.getCurrentConsecutive() != null ? entity.getCurrentConsecutive() : 0L) + 1;
        if (entity.getPrefix() != null && !entity.getPrefix().trim().isEmpty()) {
            dto.setNextNumberPreview(entity.getPrefix().trim() + "-" + next);
        } else {
            dto.setNextNumberPreview(next.toString());
        }

        return dto;
    }
}