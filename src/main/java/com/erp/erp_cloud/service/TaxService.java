package com.erp.erp_cloud.service;

import com.erp.erp_cloud.audit.AuditAction;
import com.erp.erp_cloud.audit.AuditEntity;
import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.dto.TaxRequest;
import com.erp.erp_cloud.dto.TaxResponseDTO;
import com.erp.erp_cloud.entity.ChartOfAccounts;
import com.erp.erp_cloud.entity.Tax;
import com.erp.erp_cloud.exception.DuplicateResourceException;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.ChartOfAccountsRepository;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.TaxRepository;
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
@Transactional
public class TaxService extends TenantAwareService {

    private static final Logger log = LoggerFactory.getLogger(TaxService.class);

    private final TaxRepository taxRepository;
    private final ChartOfAccountsRepository accountRepository;
    private final CompanyRepository companyRepository;
    private final com.erp.erp_cloud.repository.TaxRateRepository taxRateRepository;

    /** C5: the first rate of a tax is valid "since always", like the rates V21 migrated. */
    static final java.time.LocalDate SINCE_ALWAYS = java.time.LocalDate.of(1900, 1, 1);

    // =====================================================
    // CREATE
    // =====================================================

    public TaxResponseDTO create(TaxRequest request) {
        Long companyId = currentTenantId();

        log.debug("Creating tax with code: {} for company ID: {}", request.getCode(), companyId);

        // ADAPTED: Validate duplicate code using primitive tenant scope
        if (taxRepository.existsByCompanyIdAndCode(companyId, request.getCode())) {
            throw new DuplicateResourceException("Tax", "code", request.getCode());
        }

        Tax tax = new Tax();
        // Set the reference using proxy/ID depending on your structural mapping
        // e.g., if your entity holds Company, or if you use an entity manager reference.
        // For standard entity relations, we map fields via the request mapper helper
        // 2026-12-04: a new tax is always active; deactivate() changes it.
        tax.setActive(true);

        mapRequestToEntity(request, tax, companyId);

        Tax saved = taxRepository.save(tax);
        // C5: its first rate version (tax_rates).
        com.erp.erp_cloud.entity.TaxRate first = new com.erp.erp_cloud.entity.TaxRate();
        first.setCompanyId(companyId);
        first.setTaxId(saved.getId());
        first.setRate(saved.getRate());
        first.setValidFrom(SINCE_ALWAYS);
        first.setCreatedAt(java.time.LocalDateTime.now());
        taxRateRepository.save(first);
        audit(AuditEvent.of(AuditAction.CREATE, AuditEntity.TAX, saved.getId(), saved.getCode() + " " + saved.getName())
                .withAfter(mapToResponseDTO(saved)));
        log.info("Tax created successfully with id: {} and code: {}", saved.getId(), saved.getCode());

        return mapToResponseDTO(saved);
    }

    // =====================================================
    // READ
    // =====================================================

    @Transactional(readOnly = true)
    public List<TaxResponseDTO> listAll() {
        Long companyId = currentTenantId();

        log.debug("Listing all taxes for company ID: {}", companyId);

        // ADAPTED: Optimized multi-tenant fetch
        return taxRepository.findByCompanyIdOrderByCodeAsc(companyId)
                .stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public TaxResponseDTO findById(Long id) {
        return mapToResponseDTO(findEntityById(id));
    }

    /**
     * Internal helper to get the actual entity for internal Service use
     */
    private Tax findEntityById(Long id) {
        Long companyId = currentTenantId();

        log.debug("Finding tax by id: {} for company ID: {}", id, companyId);

        return taxRepository.findById(id)
                .filter(tax -> tax.getCompany().getId().equals(companyId))
                .orElseThrow(() -> new ResourceNotFoundException("Tax", id));
    }

    // =====================================================
    // UPDATE
    // =====================================================

    public TaxResponseDTO update(Long id, TaxRequest request) {
        Long companyId = currentTenantId();
        log.debug("Updating tax id: {} for company ID: {}", id, companyId);

        Tax existing = findEntityById(id);
        TaxResponseDTO beforeEdit = mapToResponseDTO(existing);

        // Validate code change (if code changed, check for duplicates)
        if (!existing.getCode().equals(request.getCode())) {
            if (taxRepository.existsByCompanyIdAndCode(companyId, request.getCode())) {
                throw new DuplicateResourceException("Tax", "code", request.getCode());
            }
        }

        // C5: the rate changes only with "Nueva tarifa desde" (addRate), so that
        // the history keeps every rate and the dates they applied.
        if (request.getRate() != null && existing.getRate() != null
                && request.getRate().compareTo(existing.getRate()) != 0) {
            throw new InvalidOperationException(
                    "The rate is changed with a new rate from a date, not by editing the tax.",
                    "TAX_RATE_CHANGE_NEEDS_NEW_RATE");
        }
        mapRequestToEntity(request, existing, companyId);

        Tax updated = taxRepository.save(existing);
        audit(AuditEvent.of(AuditAction.UPDATE, AuditEntity.TAX, updated.getId(), updated.getCode() + " " + updated.getName())
                .withBefore(beforeEdit).withAfter(mapToResponseDTO(updated)));
        log.info("Tax {} updated successfully", id);

        return mapToResponseDTO(updated);
    }

    // =====================================================
    // C5: RATE VERSIONS ("Nueva tarifa desde") AND DIAN CODE
    // =====================================================

    /**
     * Adds a rate starting on validFrom. It must start after the current
     * one; the current one is closed the day before. Tax.rate becomes the new
     * rate. Entries already posted keep the rate they were posted with
     * (JournalEntryItem.taxRate); new or edited entries dated from validFrom
     * on use the new one.
     */
    @Transactional
    public TaxResponseDTO addRate(Long taxId, com.erp.erp_cloud.dto.TaxRateRequest request) {
        Long companyId = currentTenantId();
        Tax tax = findEntityById(taxId);
        List<com.erp.erp_cloud.entity.TaxRate> history =
                taxRateRepository.findByCompanyIdAndTaxIdOrderByValidFromDesc(companyId, taxId);
        com.erp.erp_cloud.entity.TaxRate current = history.isEmpty() ? null : history.get(0);
        if (current != null && !request.validFrom().isAfter(current.getValidFrom())) {
            throw new InvalidOperationException(String.format(
                    "The new rate must start after %s, when the current rate started.", current.getValidFrom()),
                    "TAX_RATE_START_NOT_AFTER_CURRENT");
        }
        java.math.BigDecimal previousRate = tax.getRate();
        if (current != null) {
            current.setValidTo(request.validFrom().minusDays(1));
            taxRateRepository.save(current);
        }
        com.erp.erp_cloud.entity.TaxRate next = new com.erp.erp_cloud.entity.TaxRate();
        next.setCompanyId(companyId);
        next.setTaxId(taxId);
        next.setRate(request.rate());
        next.setValidFrom(request.validFrom());
        next.setCreatedAt(java.time.LocalDateTime.now());
        taxRateRepository.save(next);

        tax.setRate(request.rate());
        Tax saved = taxRepository.save(tax);
        audit(AuditEvent.of(AuditAction.UPDATE, AuditEntity.TAX, saved.getId(), saved.getCode() + " " + saved.getName())
                .withSummary("Nueva tarifa " + request.rate().stripTrailingZeros().toPlainString()
                        + "% desde " + request.validFrom())
                .withBefore(java.util.Map.of("rate", previousRate))
                .withAfter(java.util.Map.of("rate", request.rate(), "validFrom", request.validFrom().toString())));
        log.info("Tax {} new rate {} from {}", taxId, request.rate(), request.validFrom());
        return mapToResponseDTO(saved);
    }

    @Transactional(readOnly = true)
    public List<com.erp.erp_cloud.dto.TaxRateDTO> rateHistory(Long taxId) {
        Long companyId = currentTenantId();
        findEntityById(taxId);
        return taxRateRepository.findByCompanyIdAndTaxIdOrderByValidFromDesc(companyId, taxId).stream()
                .map(r -> new com.erp.erp_cloud.dto.TaxRateDTO(r.getId(), r.getRate(), r.getValidFrom(),
                        r.getValidTo(), r.getCreatedAt(), r.getCreatedBy()))
                .toList();
    }

    /** The given DIAN code, or the one suggested by the type; a tax must end up with one. */
    private static String resolveDianCode(TaxRequest request) {
        String given = request.getDianTaxCode();
        if (given != null && !given.isBlank()) {
            return com.erp.erp_cloud.enums.DianTaxCode.ofCode(given)
                    .map(com.erp.erp_cloud.enums.DianTaxCode::code)
                    .orElseThrow(() -> new InvalidOperationException(
                            "Unknown DIAN tax code: " + given, "INVALID_DIAN_TAX_CODE"));
        }
        return com.erp.erp_cloud.enums.DianTaxCode.suggestFor(request.getType(), request.getCategory())
                .map(com.erp.erp_cloud.enums.DianTaxCode::code)
                .orElseThrow(() -> new InvalidOperationException(
                        "Choose the DIAN tax code of this tax.", "DIAN_TAX_CODE_REQUIRED"));
    }

    // =====================================================
    // ACTIVATE / DEACTIVATE
    // =====================================================

    public void deactivate(Long id) {
        log.debug("Deactivating tax id: {}", id);

        Tax tax = findEntityById(id);
        tax.setActive(false);
        taxRepository.save(tax);
        audit(AuditEvent.of(AuditAction.DEACTIVATE, AuditEntity.TAX, tax.getId(), tax.getCode() + " " + tax.getName()));

        log.info("Tax {} deactivated successfully", id);
    }

    public void activate(Long id) {
        log.debug("Activating tax id: {}", id);

        Tax tax = findEntityById(id);
        tax.setActive(true);
        taxRepository.save(tax);
        audit(AuditEvent.of(AuditAction.ACTIVATE, AuditEntity.TAX, tax.getId(), tax.getCode() + " " + tax.getName()));

        log.info("Tax {} activated successfully", id);
    }

    // =====================================================
    // MAPPING HELPERS
    // =====================================================

    /**
     * Maps request DTO to entity using current tenant isolation rules
     */
    private void mapRequestToEntity(TaxRequest request, Tax entity, Long companyId) {
        entity.setCode(request.getCode());
        entity.setName(request.getName());
        entity.setType(request.getType());
        entity.setCategory(request.getCategory());
        entity.setRate(request.getRate());
        entity.setRequiresBase(request.isRequiresBase());
        entity.setMinimumBase(request.getMinimumBase());
        entity.setSign(request.getSign());
        entity.setDianTaxCode(resolveDianCode(request));

        entity.setCompany(companyRepository.getReferenceById(companyId));
        // Validate and set ChartOfAccount restricted by primitive tenant ID
        ChartOfAccounts account = accountRepository.findById(request.getAccountId())
                .filter(acc -> acc.getCompany().getId().equals(companyId))
                .orElseThrow(() -> new ResourceNotFoundException("ChartOfAccount", request.getAccountId()));

        // Business rule: Tax account must be a posting account
        if (!account.isPostingAccount()) {
            throw new InvalidOperationException(
                    String.format("Account %s is not a posting account and cannot be used for taxes.", account.getCode())
            );
        }

        // Business rule: Tax account must be active
        if (!account.isActive()) {
            throw new InvalidOperationException(
                    String.format("Account %s is inactive and cannot be used for taxes.", account.getCode())
            );
        }

        entity.setAccount(account);
    }

    /**
     * Maps entity to response DTO
     */
    private TaxResponseDTO mapToResponseDTO(Tax entity) {
        if (entity == null) {
            return null;
        }

        TaxResponseDTO dto = new TaxResponseDTO();
        dto.setId(entity.getId());
        dto.setCode(entity.getCode());
        dto.setName(entity.getName());
        dto.setType(entity.getType());
        dto.setCategory(entity.getCategory());
        dto.setRate(entity.getRate());
        dto.setRequiresBase(entity.isRequiresBase());
        dto.setMinimumBase(entity.getMinimumBase());
        dto.setSign(entity.getSign());
        dto.setActive(entity.isActive());
        dto.setDianTaxCode(entity.getDianTaxCode());
        dto.setDianTaxName(com.erp.erp_cloud.enums.DianTaxCode.ofCode(entity.getDianTaxCode())
                .map(com.erp.erp_cloud.enums.DianTaxCode::label).orElse(null));
        if (entity.getId() != null && entity.getCompany() != null) {
            List<com.erp.erp_cloud.entity.TaxRate> versions = taxRateRepository
                    .findByCompanyIdAndTaxIdOrderByValidFromDesc(entity.getCompany().getId(), entity.getId());
            dto.setRateValidFrom(versions.stream().findFirst()
                    .map(com.erp.erp_cloud.entity.TaxRate::getValidFrom).orElse(null));
            dto.setRates(versions.stream()
                    .map(r -> new com.erp.erp_cloud.dto.TaxRateDTO(r.getId(), r.getRate(), r.getValidFrom(),
                            r.getValidTo(), r.getCreatedAt(), r.getCreatedBy()))
                    .toList());
        }

        // Account info
        if (entity.getAccount() != null) {
            dto.setAccountId(entity.getAccount().getId());
            dto.setAccountCode(entity.getAccount().getCode());
            dto.setAccountName(entity.getAccount().getName());
        }

        // Audit fields
        dto.setCreatedAt(entity.getCreatedAt());
        dto.setUpdatedAt(entity.getUpdatedAt());

        // Formatted display for UI dropdowns
        // e.g., "IVA - 19% (D)"
        dto.setFullDescription(
                String.format("%s - %s%% (%s)",
                        entity.getName(),
                        entity.getRate(),
                        entity.getSign())
        );

        // Full tax description with account info
        // e.g., "IVA 19% (Account 240801)"
        if (entity.getAccount() != null) {
            dto.setFullTaxDescription(
                    String.format("%s %s%% (Account %s)",
                            entity.getName(),
                            entity.getRate(),
                            entity.getAccount().getCode())
            );
        } else {
            // Fallback if account is somehow null
            dto.setFullTaxDescription(
                    String.format("%s %s%%",
                            entity.getName(),
                            entity.getRate())
            );
        }

        return dto;
    }
}