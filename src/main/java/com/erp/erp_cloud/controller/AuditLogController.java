package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.audit.AuditLogPageDTO;
import com.erp.erp_cloud.audit.AuditLogQueryService;
import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Bitácora general, paso 4 (2026-12-04): the audit-log report. */
@RestController
@RequestMapping("/api/v1/audit-logs")
@Tag(name = "Audit log", description = "Who did what and when, per company (read only)")
@PreAuthorize(Perm.AUDIT_VIEW)
public class AuditLogController {

    private final AuditLogQueryService queryService;

    public AuditLogController(AuditLogQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    @Operation(summary = "Search the audit log", description = "Company + date range (Colombia time), optional user, action, entity and text. Newest first.")
    public ResponseEntity<ApiResponse<AuditLogPageDTO>> search(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String user,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entity,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        AuditLogPageDTO data = queryService.search(from, to, user, action, entity, q, page, size);
        return ResponseEntity.ok(new ApiResponse<>("Audit log retrieved", true, data));
    }

    @GetMapping("/users")
    @Operation(summary = "Users in the audit log", description = "E-mails that appear in this company's audit log, for the user filter.")
    public ResponseEntity<ApiResponse<List<String>>> users() {
        return ResponseEntity.ok(new ApiResponse<>("Audit log users", true, queryService.users()));
    }
}
