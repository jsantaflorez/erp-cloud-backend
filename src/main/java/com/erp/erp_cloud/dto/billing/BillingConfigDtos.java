package com.erp.erp_cloud.dto.billing;

import com.erp.erp_cloud.enums.BillingCertificateStatus;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.NumberingResolutionStatus;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** FE paso 5.4 D: requests and views of the electronic-invoicing configuration. No view ever carries a secret. */
public final class BillingConfigDtos {

    private BillingConfigDtos() {}

    /** Settings the company administrator edits. Secrets (PIN, certificate, technical keys) have their own calls. */
    public record SettingsRequest(
            @NotNull BillingEnvironment environment,
            @Size(max = 100) String softwareId,
            @Size(max = 100) String testSetId,
            @NotBlank @Size(max = 100) @Pattern(regexp = "[A-Z0-9-]+(;[A-Z0-9-]+)*", message = "Use codigos separados por ';', p. ej. O-13;O-15")
            String taxLevelCodes,
            @Email @Size(max = 150) String senderEmail) {}

    public record SettingsView(
            BillingEnvironment environment, String softwareId, String testSetId, String taxLevelCodes, String senderEmail,
            boolean invoicingEnabled, LocalDateTime enabledAt, boolean pinConfigured, CertificateView activeCertificate,
            long activeResolutions) {}

    public record PinRequest(@NotBlank @Size(max = 100) String pin) {}

    public record TechnicalKeyRequest(@NotBlank @Size(max = 200) String technicalKey) {}

    public record CertificateView(Long id, String subject, String issuer, String serialNumber, LocalDateTime validFrom,
                                  LocalDateTime validTo, BillingCertificateStatus status, LocalDateTime activatedAt,
                                  LocalDateTime retiredAt) {}

    public record ResolutionRequest(
            @NotNull SalesDocumentKind docKind,
            @Size(max = 50) String resolutionNumber, // obligatoria solo para facturas (FV); las notas no tienen resolucion DIAN
            LocalDate resolutionDate,
            @Size(max = 4) @Pattern(regexp = "[A-Z0-9]*", message = "Prefijo: solo letras mayusculas y numeros") String prefix,
            @NotNull @Positive Long rangeFrom,
            @NotNull @Positive Long rangeTo,
            @NotNull LocalDate validFrom,
            @NotNull LocalDate validTo,
            @Size(max = 200) String technicalKey) {}

    public record ResolutionView(Long id, SalesDocumentKind docKind, String resolutionNumber, LocalDate resolutionDate,
                                 String prefix, Long rangeFrom, Long rangeTo, Long nextNo, LocalDate validFrom,
                                 LocalDate validTo, NumberingResolutionStatus status, boolean technicalKeyConfigured) {}
}
