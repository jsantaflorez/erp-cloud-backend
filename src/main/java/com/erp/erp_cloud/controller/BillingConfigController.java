package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.CertificateView;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.PinRequest;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.ResolutionRequest;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.ResolutionView;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.SettingsRequest;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.SettingsView;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.TechnicalKeyRequest;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.security.Perm;
import com.erp.erp_cloud.security.UserPrincipal;
import com.erp.erp_cloud.service.billing.BillingConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * FE paso 5.4 D: electronic-invoicing configuration of the company of the token. Company settings permission
 * (the company administrator). Secrets go in, never come out: no response carries the PIN, the certificate, its
 * password or a technical key.
 */
@RestController
@RequestMapping("/api/v1/billing")
@Tag(name = "Billing configuration", description = "Facturacion electronica: configuracion por empresa")
@RequiredArgsConstructor
@PreAuthorize(Perm.COMPANY_SETTINGS)
public class BillingConfigController {

    /** A .p12/.pfx is a few KB; anything bigger is not a certificate. */
    static final long MAX_CERTIFICATE_BYTES = 64 * 1024;

    private final BillingConfigService config;

    @GetMapping("/settings")
    @Operation(summary = "Configuracion de facturacion electronica de la empresa (sin secretos)")
    public ResponseEntity<ApiResponse<SettingsView>> settings() {
        return ResponseEntity.ok(new ApiResponse<>("OK", true, config.settings()));
    }

    @PutMapping("/settings")
    @Operation(summary = "Guardar ambiente, software, TestSetId, responsabilidades fiscales y correo de envio")
    public ResponseEntity<ApiResponse<SettingsView>> saveSettings(@Valid @RequestBody SettingsRequest request) {
        return ResponseEntity.ok(new ApiResponse<>("Configuracion guardada", true, config.saveSettings(request)));
    }

    @PutMapping("/settings/pin")
    @Operation(summary = "Guardar el PIN del software (va a Secret Manager)")
    public ResponseEntity<ApiResponse<Void>> savePin(@Valid @RequestBody PinRequest request) {
        config.savePin(request.pin());
        return ResponseEntity.ok(new ApiResponse<>("PIN guardado", true, null));
    }

    @PutMapping("/settings/enabled")
    @Operation(summary = "Activar o desactivar la facturacion electronica (activar exige la configuracion completa)")
    public ResponseEntity<ApiResponse<SettingsView>> setEnabled(@RequestParam boolean enabled,
                                                                @AuthenticationPrincipal UserPrincipal user) {
        return ResponseEntity.ok(new ApiResponse<>(enabled ? "Facturacion activada" : "Facturacion desactivada", true,
                config.setEnabled(enabled, user == null ? null : user.getId())));
    }

    @PostMapping(value = "/certificates", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Cargar el certificado digital (.p12/.pfx) y su clave; queda activo y retira el anterior")
    public ResponseEntity<ApiResponse<CertificateView>> uploadCertificate(@RequestPart("file") MultipartFile file,
                                                                          @RequestPart("password") String password) throws IOException {
        if (file.isEmpty() || file.getSize() > MAX_CERTIFICATE_BYTES) {
            throw new InvalidOperationException("Archivo de certificado vacio o demasiado grande.", "BILLING_CERTIFICATE_FILE");
        }
        byte[] p12 = file.getBytes();
        char[] pw = password.toCharArray();
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(new ApiResponse<>("Certificado cargado", true, config.uploadCertificate(p12, pw)));
        } finally {
            Arrays.fill(p12, (byte) 0);
            Arrays.fill(pw, '\0');
        }
    }

    @GetMapping("/certificates")
    @Operation(summary = "Certificados de la empresa (activo, retirados)")
    public ResponseEntity<ApiResponse<List<CertificateView>>> certificates() {
        return ResponseEntity.ok(new ApiResponse<>("OK", true, config.certificates()));
    }

    @GetMapping("/resolutions")
    @Operation(summary = "Resoluciones de numeracion de la empresa")
    public ResponseEntity<ApiResponse<List<ResolutionView>>> resolutions() {
        return ResponseEntity.ok(new ApiResponse<>("OK", true, config.resolutions()));
    }

    @PostMapping("/resolutions")
    @Operation(summary = "Registrar una resolucion de numeracion (con su clave tecnica)")
    public ResponseEntity<ApiResponse<ResolutionView>> createResolution(@Valid @RequestBody ResolutionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("Resolucion registrada", true, config.createResolution(request)));
    }

    @PutMapping("/resolutions/{id}/technical-key")
    @Operation(summary = "Guardar la clave tecnica de una resolucion (va a Secret Manager)")
    public ResponseEntity<ApiResponse<ResolutionView>> saveTechnicalKey(@PathVariable Long id, @Valid @RequestBody TechnicalKeyRequest request) {
        return ResponseEntity.ok(new ApiResponse<>("Clave tecnica guardada", true, config.saveTechnicalKey(id, request.technicalKey())));
    }
}
