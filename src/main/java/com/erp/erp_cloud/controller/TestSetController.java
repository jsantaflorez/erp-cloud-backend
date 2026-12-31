package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.dto.billing.TestSetDtos.DocumentRow;
import com.erp.erp_cloud.dto.billing.TestSetDtos.InvoiceRequest;
import com.erp.erp_cloud.dto.billing.TestSetDtos.RefreshRequest;
import com.erp.erp_cloud.dto.billing.TestSetDtos.Summary;
import com.erp.erp_cloud.security.Perm;
import com.erp.erp_cloud.service.billing.TestSetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * FE paso 5.5: habilitacion test set assistant of the company of the token. Same permission as the billing
 * configuration (COMPANY_SETTINGS): habilitating the company is the administrator's job.
 */
@RestController
@RequestMapping("/api/v1/billing/test-set")
@Tag(name = "Billing test set", description = "Facturacion electronica: set de pruebas de habilitacion")
@RequiredArgsConstructor
@PreAuthorize(Perm.COMPANY_SETTINGS)
public class TestSetController {

    private final TestSetService testSet;

    @GetMapping
    @Operation(summary = "Estado del set de pruebas: documentos enviados por estado y ultima respuesta de la DIAN")
    public ResponseEntity<ApiResponse<Summary>> summary() {
        return ResponseEntity.ok(new ApiResponse<>("OK", true, testSet.summary()));
    }

    @PostMapping("/invoices")
    @Operation(summary = "Crear, emitir, firmar y enviar UNA factura de prueba al set")
    public ResponseEntity<ApiResponse<DocumentRow>> createAndSend(@RequestBody InvoiceRequest request) {
        return ResponseEntity.ok(new ApiResponse<>("Factura de prueba enviada", true, testSet.createAndSend(request)));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Consultar en la DIAN el resultado de hasta 5 documentos del set")
    public ResponseEntity<ApiResponse<Summary>> refresh(@RequestBody RefreshRequest request) {
        return ResponseEntity.ok(new ApiResponse<>("Consultado", true, testSet.refresh(request == null ? null : request.documentIds())));
    }
}
