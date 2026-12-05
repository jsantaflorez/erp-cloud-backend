package com.erp.erp_cloud.controller;

import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.posting.PostingInboxItemDTO;
import com.erp.erp_cloud.posting.PostingInboxPageDTO;
import com.erp.erp_cloud.posting.PostingInboxService;
import com.erp.erp_cloud.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** C3 paso 3: inbox of the entries the modules asked to post ("Pendientes por contabilizar"). */
@RestController
@RequestMapping("/api/v1/posting-requests")
@Tag(name = "Posting inbox", description = "Module entries waiting to be posted, posted or failed")
@PreAuthorize(Perm.JOURNAL_ENTRY_READ)
public class PostingInboxController {

    private final PostingInboxService service;

    public PostingInboxController(PostingInboxService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List the inbox", description = "Newest first; status = PENDING, POSTED, FAILED or CANCELLED (empty = all).")
    public ResponseEntity<ApiResponse<PostingInboxPageDTO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(new ApiResponse<>("Posting inbox", true, service.list(status, page, size)));
    }

    @PostMapping("/{id}/retry")
    @PreAuthorize(Perm.JOURNAL_ENTRY_CREATE)
    @Operation(summary = "Retry a failed request", description = "FAILED -> PENDING; the relay posts it in its next run.")
    public ResponseEntity<ApiResponse<PostingInboxItemDTO>> retry(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>("Queued again", true, service.retry(id)));
    }
}
