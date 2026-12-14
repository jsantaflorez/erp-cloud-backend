package com.erp.erp_cloud.service;

import com.erp.erp_cloud.audit.AuditAction;
import com.erp.erp_cloud.audit.AuditEntity;
import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.dto.CreateUserRequest;
import com.erp.erp_cloud.dto.ImportChartTemplateRequest;
import com.erp.erp_cloud.dto.platform.CompanyProvisioningResultDTO;
import com.erp.erp_cloud.dto.platform.CreateCompanyRequest;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.DocumentType;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.CityRepository;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.DocumentTypeRepository;
import com.erp.erp_cloud.repository.UserRepository;
import com.erp.erp_cloud.security.StandardProfile;
import com.erp.erp_cloud.security.context.TenantContext;
import com.erp.erp_cloud.service.base.TenantAwareService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Alta de empresas, paso 2 (2026-12-07): creates a company ready to work, in
 * ONE transaction (any failure leaves nothing behind):
 *  1. the company (tenant_id and NIT not repeated);
 *  2. its 5 standard profiles (StandardProfileSeeder);
 *  3. inside the NEW company's context: the PUC template (if chosen) with
 *     only the chosen activation packages left active (V28, 2026-12-12), the
 *     basic document types (CE, RC, NC, CC, FV -- decided with the user) and
 *     the first administrator (new or existing user, profile Administrador).
 * Only for the platform administrator (users.platform_admin, V26). The
 * caller's tenant context is restored afterwards.
 */
@Service
public class CompanyProvisioningService extends TenantAwareService {

    private static final Logger log = LoggerFactory.getLogger(CompanyProvisioningService.class);

    /** Basic document types of a new company: code -> name. */
    static final List<String[]> BASIC_DOCUMENT_TYPES = List.of(
            new String[]{"CE", "Comprobante de Egreso"},
            new String[]{"RC", "Recibo de Caja"},
            new String[]{"NC", "Nota Contable"},
            new String[]{"CC", "Causación"},
            new String[]{"FV", "Factura de Venta"});

    private final CompanyRepository companies;
    private final CityRepository cities;
    private final UserRepository users;
    private final DocumentTypeRepository documentTypes;
    private final StandardProfileSeeder profileSeeder;
    private final ChartAccountTemplateImportService chartImporter;
    private final UserManagementService userManagement;
    private final ChartActivationService chartActivation;

    public CompanyProvisioningService(CompanyRepository companies, CityRepository cities, UserRepository users,
                                      DocumentTypeRepository documentTypes, StandardProfileSeeder profileSeeder,
                                      ChartAccountTemplateImportService chartImporter,
                                      UserManagementService userManagement,
                                      ChartActivationService chartActivation) {
        this.companies = companies;
        this.cities = cities;
        this.users = users;
        this.documentTypes = documentTypes;
        this.profileSeeder = profileSeeder;
        this.chartImporter = chartImporter;
        this.userManagement = userManagement;
        this.chartActivation = chartActivation;
    }

    @Transactional
    public CompanyProvisioningResultDTO create(CreateCompanyRequest req) {
        String taxId = req.taxId().replaceAll("[^0-9]", "");
        if (taxId.isEmpty()) {
            throw new InvalidOperationException("The NIT must have digits.", "COMPANY_TAX_ID_INVALID");
        }
        if (companies.existsByTaxId(taxId)) {
            throw new InvalidOperationException("A company with that NIT already exists.", "COMPANY_TAX_ID_TAKEN");
        }
        String tenantId = tenantIdFor(req.tenantId(), req.legalName());
        if (companies.findByTenantId(tenantId).isPresent()) {
            throw new InvalidOperationException("That company identifier is already in use.", "COMPANY_TENANT_ID_TAKEN");
        }
        // Activacion por paquetes (V28): validated before creating anything.
        boolean usePackages = req.chartTemplate() != null
                && chartActivation.validateChoice(req.chartTemplate(), req.entityType(), req.sectors(), req.modules());
        City city = cities.findById(req.cityId())
                .orElseThrow(() -> new ResourceNotFoundException("City with ID " + req.cityId() + " not found"));
        String adminEmail = req.adminEmail().trim().toLowerCase(Locale.ROOT);
        boolean adminIsNew = users.findByEmail(adminEmail).isEmpty();

        Company company = new Company();
        company.setLegalName(req.legalName().trim().toUpperCase(Locale.ROOT));
        company.setTaxId(taxId);
        company.setTaxRegime(req.taxRegime());
        company.setCity(city);
        company.setEmail(req.email().trim().toLowerCase(Locale.ROOT));
        company.setTenantId(tenantId);
        company.setFunctionalCurrency("COP");
        company.setActive(true);
        company = companies.saveAndFlush(company);
        Long companyId = company.getId();

        Map<StandardProfile, Role> profiles = profileSeeder.seed(companyId);

        // Steps that read the tenant from the context run as the NEW company.
        Long previousId = null;
        Company previousCompany = null;
        try {
            previousId = TenantContext.getCurrentTenant();
            previousCompany = TenantContext.getCurrentCompany();
        } catch (IllegalStateException ignored) {
            // the caller had only the id, or no context at all
        }
        int accounts = 0;
        Integer accountsActive = null;
        List<String> createdTypes = new ArrayList<>();
        try {
            TenantContext.setContext(company);
            if (req.chartTemplate() != null) {
                accounts = chartImporter.importTemplate(new ImportChartTemplateRequest(req.chartTemplate()))
                        .accountsCreated();
            }
            for (String[] dt : BASIC_DOCUMENT_TYPES) {
                DocumentType d = new DocumentType();
                d.setCompany(company);
                d.setCode(dt[0]);
                d.setName(dt[1]);
                d.setPrefix(dt[0]);
                d.setCurrentConsecutive(0L);
                d.setActive(true);
                d.setAccounting(true);
                documentTypes.save(d);
                createdTypes.add(dt[0]);
            }
            if (usePackages) {
                accountsActive = chartActivation.apply(companyId, req.chartTemplate(), req.entityType(),
                        req.sectors(), req.modules());
            }
            userManagement.createOrInviteUser(new CreateUserRequest(adminEmail, req.adminFirstName(),
                    req.adminLastName(), req.adminPassword(),
                    List.of(profiles.get(StandardProfile.COMPANY_ADMIN).getId())));
            audit(AuditEvent.of(AuditAction.CREATE, AuditEntity.COMPANY, companyId, company.getLegalName())
                    .withSummary("Empresa creada desde la plataforma: " + profiles.size() + " perfiles, "
                            + accounts + " cuentas"
                            + (accountsActive == null ? "" : " (" + accountsActive + " activas: " + req.entityType()
                                    + ", " + req.sectors() + ", " + (req.modules() == null ? "[]" : req.modules()) + ")")
                            + ", tipos " + createdTypes + ", administrador " + adminEmail));
        } finally {
            if (previousCompany != null) {
                TenantContext.setContext(previousCompany);
            } else if (previousId != null) {
                TenantContext.setCurrentTenant(previousId);
            } else {
                TenantContext.clear();
            }
        }

        log.info("COMPANY_PROVISIONED | companyId: {} | tenantId: {} | accounts: {} | admin: {}",
                companyId, tenantId, accounts, adminEmail);
        return new CompanyProvisioningResultDTO(companyId, tenantId, company.getLegalName(),
                profiles.values().stream().map(Role::getName).toList(), accounts, accountsActive, createdTypes,
                adminEmail, adminIsNew);
    }

    /** Lowercase letters, digits and dashes, 3 to 50 chars; derived from the legal name when empty. */
    static String tenantIdFor(String requested, String legalName) {
        String base = requested == null || requested.isBlank() ? legalName : requested;
        String slug = Normalizer.normalize(base, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (slug.length() > 50) {
            slug = slug.substring(0, 50).replaceAll("-$", "");
        }
        if (slug.length() < 3) {
            throw new InvalidOperationException("The company identifier needs at least 3 letters or digits.",
                    "COMPANY_TENANT_ID_INVALID");
        }
        return slug;
    }
}
