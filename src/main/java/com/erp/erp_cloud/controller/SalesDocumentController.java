package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.dto.billing.SalesDocumentViews.DocumentView;
import com.erp.erp_cloud.dto.billing.SalesDocumentViews.SubmissionView;
import com.erp.erp_cloud.dto.billing.SalesDraftRequest;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.SalesDocumentRepository;
import com.erp.erp_cloud.security.Perm;
import com.erp.erp_cloud.security.context.TenantContext;
import com.erp.erp_cloud.service.billing.DianBillingService;
import com.erp.erp_cloud.service.billing.SalesDocumentPdfService;
import com.erp.erp_cloud.service.billing.SalesDocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * FE paso 5.4 D2: sales invoices of the company of the token. Reading needs INVOICE_READ; creating, issuing, signing
 * and sending need INVOICE_ISSUE (by default only the Administrador profile has them, V33).
 * Flow: draft -> issue (takes the number) -> sign -> send -> status.
 */
@RestController
@RequestMapping("/api/v1/sales-documents")
@Tag(name = "Sales documents", description = "Facturacion electronica: facturas de venta y envio a la DIAN")
@RequiredArgsConstructor
@PreAuthorize(Perm.INVOICE_READ)
public class SalesDocumentController {

    private final SalesDocumentService sales;
    private final SalesDocumentPdfService pdf;
    private final DianBillingService billing;
    private final SalesDocumentRepository documents;

    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "Documentos de venta de la empresa, del mas reciente al mas antiguo")
    public ResponseEntity<ApiResponse<Page<DocumentView>>> list(@RequestParam(defaultValue = "0") int page,
                                                                @RequestParam(defaultValue = "50") int size) {
        Page<DocumentView> data = documents.findByCompanyIdOrderByIdDesc(TenantContext.getCurrentTenant(),
                PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 200))).map(DocumentView::of);
        return ResponseEntity.ok(new ApiResponse<>("OK", true, data));
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    @Operation(summary = "Un documento de venta")
    public ResponseEntity<ApiResponse<DocumentView>> get(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>("OK", true, DocumentView.of(documents
                .findByIdAndCompanyId(id, TenantContext.getCurrentTenant())
                .orElseThrow(() -> new InvalidOperationException("Documento no encontrado.", "SALES_DOCUMENT_NOT_FOUND")))));
    }

    @PreAuthorize(Perm.INVOICE_ISSUE)
    @PostMapping
    @Operation(summary = "Crear o reemplazar un borrador (las lineas se reemplazan completas)")
    public ResponseEntity<ApiResponse<DocumentView>> saveDraft(@RequestBody SalesDraftRequest request) {
        return ResponseEntity.status(request.id() == null ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new ApiResponse<>("Borrador guardado", true, DocumentView.of(sales.saveDraft(request))));
    }

    @PreAuthorize(Perm.INVOICE_ISSUE)
    @PostMapping("/{id}/issue")
    @Operation(summary = "Emitir: toma el siguiente numero de la resolucion activa y congela el documento")
    public ResponseEntity<ApiResponse<DocumentView>> issue(@PathVariable Long id, @RequestParam(defaultValue = "") String prefix) {
        return ResponseEntity.ok(new ApiResponse<>("Documento emitido", true, DocumentView.of(sales.issue(id, prefix))));
    }

    @PreAuthorize(Perm.INVOICE_ISSUE)
    @PostMapping("/{id}/sign")
    @Operation(summary = "Firmar el documento emitido (una sola vez)")
    public ResponseEntity<ApiResponse<DocumentView>> sign(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>("Documento firmado", true, DocumentView.of(billing.sign(id))));
    }

    @PreAuthorize(Perm.INVOICE_ISSUE)
    @PostMapping("/{id}/send")
    @Operation(summary = "Enviar a la DIAN (reenvio seguro: consulta antes si el intento anterior quedo sin respuesta)")
    public ResponseEntity<ApiResponse<SubmissionView>> send(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>("Enviado", true, SubmissionView.of(billing.send(id))));
    }

    @PreAuthorize(Perm.INVOICE_ISSUE)
    @PostMapping("/{id}/status")
    @Operation(summary = "Consultar en la DIAN el resultado del ultimo envio")
    public ResponseEntity<ApiResponse<SubmissionView>> status(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>("Consultado", true, SubmissionView.of(billing.refreshStatus(id))));
    }

    @GetMapping("/{id}/lines")
    @Operation(summary = "Lineas del documento con sus impuestos (p. ej. para iniciar una nota credito o debito)")
    public ResponseEntity<ApiResponse<List<com.erp.erp_cloud.dto.billing.SalesDocumentViews.LineView>>> lines(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>("OK", true, sales.lines(id)));
    }

    @GetMapping("/{id}/submissions")
    @Operation(summary = "Intentos de envio y consulta a la DIAN del documento")
    public ResponseEntity<ApiResponse<List<SubmissionView>>> submissions(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>("OK", true, billing.submissions(id).stream().map(SubmissionView::of).toList()));
    }

    @GetMapping(value = "/{id}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @Operation(summary = "Representacion grafica (PDF) del documento")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"documento-" + id + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf.pdf(id));
    }
}
