package com.erp.erp_cloud.service.billing.dian;

import java.util.List;

/**
 * FE paso 5.3: what the DIAN answered, already parsed. Only data: the caller decides the document state and stores
 * {@code rawXml} with the document (Cloud Storage, design 5.2).
 *
 * @param zipKey       track id returned by the asynchronous services (SendTestSetAsync); null otherwise
 * @param valid        IsValid of the validation (null when the DIAN did not validate yet, e.g. right after an async send)
 * @param statusCode   "00" accepted, "66" in process, "90"/"99" rejected... (annex, web service section)
 * @param errors       rule messages, e.g. "Regla: FAK61, Rechazo: ..." (rejections and notifications)
 * @param documentKey  CUFE/CUDE the DIAN computed (XmlDocumentKey)
 * @param applicationResponseBase64 ApplicationResponse signed by the DIAN (XmlBase64Bytes), kept as proof
 */
public record DianResponse(
        int httpStatus,
        String zipKey,
        Boolean valid,
        String statusCode,
        String statusDescription,
        String statusMessage,
        List<String> errors,
        String documentKey,
        String xmlFileName,
        String applicationResponseBase64,
        String rawXml) {

    public boolean accepted() {
        return Boolean.TRUE.equals(valid) && "00".equals(statusCode);
    }
}
