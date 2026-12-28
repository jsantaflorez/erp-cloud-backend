package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.BillingChannel;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.DianOperation;
import com.erp.erp_cloud.enums.DianOutcome;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * FE (V31): one attempt to send a document to the DIAN or to ask its status. Rows are never updated after the
 * attempt ends: a resend is a new row with the next attempt number. The full DIAN answer lives in Cloud Storage
 * (responseObject, always under company/&lt;companyId&gt;/).
 */
@Entity
@Table(name = "dian_submissions")
@Getter
@Setter
public class DianSubmission extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "document_id", nullable = false)
    private Long documentId;

    @Column(name = "attempt", nullable = false)
    private Integer attempt;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20)
    private BillingChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(name = "environment", nullable = false, length = 15)
    private BillingEnvironment environment;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation", nullable = false, length = 15)
    private DianOperation operation;

    @Column(name = "zip_name", length = 40)
    private String zipName;

    @Column(name = "track_id", length = 100)
    private String trackId;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private DianOutcome outcome;

    @Column(name = "status_code", length = 10)
    private String statusCode;

    @Column(name = "status_message", length = 1000)
    private String statusMessage;

    @Column(name = "errors_text", columnDefinition = "text")
    private String errorsText;

    @Column(name = "response_object", length = 512)
    private String responseObject;
}
