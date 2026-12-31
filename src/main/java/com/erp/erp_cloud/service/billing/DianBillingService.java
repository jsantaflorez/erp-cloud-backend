package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.BillingCertificate;
import com.erp.erp_cloud.entity.BillingSettings;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.DianSubmission;
import com.erp.erp_cloud.entity.FiscalResponsibility;
import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.entity.Product;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.entity.SalesDocumentLine;
import com.erp.erp_cloud.entity.SalesDocumentLineTax;
import com.erp.erp_cloud.entity.ThirdParty;
import com.erp.erp_cloud.entity.ThirdPartyFiscalResponsibility;
import com.erp.erp_cloud.enums.BillingCertificateStatus;
import com.erp.erp_cloud.enums.BillingChannel;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.DianOperation;
import com.erp.erp_cloud.enums.DianOutcome;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.BillingCertificateRepository;
import com.erp.erp_cloud.repository.BillingSettingsRepository;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.DianSubmissionRepository;
import com.erp.erp_cloud.repository.FiscalResponsibilityRepository;
import com.erp.erp_cloud.repository.NumberingResolutionRepository;
import com.erp.erp_cloud.repository.ProductRepository;
import com.erp.erp_cloud.repository.SalesDocumentLineRepository;
import com.erp.erp_cloud.repository.SalesDocumentLineTaxRepository;
import com.erp.erp_cloud.repository.SalesDocumentRepository;
import com.erp.erp_cloud.repository.ThirdPartyFiscalResponsibilityRepository;
import com.erp.erp_cloud.repository.ThirdPartyRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import com.erp.erp_cloud.service.billing.dian.DianFileNames;
import com.erp.erp_cloud.service.billing.dian.DianInvoiceXmlBuilder;
import com.erp.erp_cloud.service.billing.dian.DianResponse;
import com.erp.erp_cloud.service.billing.dian.DianServiceException;
import com.erp.erp_cloud.service.billing.dian.DianSigningCredential;
import com.erp.erp_cloud.service.billing.dian.DianSoapClient;
import com.erp.erp_cloud.service.billing.dian.DianXmlSigner;
import com.erp.erp_cloud.service.billing.storage.BillingStorage;
import com.erp.erp_cloud.service.billing.storage.BillingStoragePaths;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * FE paso 5.4: sign an ISSUED sales invoice and deliver it to the DIAN, for the company of the token only.
 *
 * sign(): builds the XML (DianInvoiceMapper + DianInvoiceXmlBuilder), signs it with the active certificate, assigns
 * the file name ONCE (yearly consecutive) and stores the signed XML in Cloud Storage. A document is signed once:
 * every resend uses the same signed XML, same number and same CUFE (design 5.1).
 *
 * send(): never inside a database transaction while waiting for the DIAN. If the previous attempt had no answer
 * (TRANSPORT_ERROR) or is still in process, it first asks the status by CUFE so the document is never sent twice.
 * Each call to the DIAN is one row of dian_submissions; the full answer goes to Cloud Storage.
 *
 * refreshStatus(): asks the DIAN for the result of the last asynchronous send (habilitacion) by its ZipKey.
 */
@Service
@RequiredArgsConstructor
public class DianBillingService extends TenantAwareService {

    static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    private final SalesDocumentRepository documents;
    private final SalesDocumentLineRepository lines;
    private final SalesDocumentLineTaxRepository lineTaxes;
    private final ProductRepository products;
    private final ThirdPartyRepository thirdParties;
    private final ThirdPartyFiscalResponsibilityRepository customerResponsibilities;
    private final FiscalResponsibilityRepository responsibilities;
    private final CompanyRepository companies;
    private final BillingSettingsRepository settingsRepository;
    private final BillingCertificateRepository certificates;
    private final NumberingResolutionRepository resolutions;
    private final DianSubmissionRepository submissions;
    private final BillingFileCounterService fileCounter;
    private final DianCredentialService credentials;
    private final BillingStorage storage;
    private final DianClientFactory clients;
    private final TransactionTemplate tx;
    /** Colombian time. Not a constructor argument: tests replace it. */
    Clock clock = Clock.system(BOGOTA);

    // ------------------------------------------------------------------ sign

    public SalesDocument sign(Long documentId) {
        long companyId = currentTenantId();
        return tx.execute(status -> {
            SalesDocument doc = document(companyId, documentId);
            if (doc.getSignedXmlObject() != null) return doc;
            if (doc.getStatus() != SalesDocumentStatus.ISSUED) {
                throw new InvalidOperationException("Solo se firma un documento emitido.", "BILLING_NOT_ISSUED");
            }
            BillingSettings settings = settings(companyId);
            if (!settings.isInvoicingEnabled()) {
                throw new InvalidOperationException("La facturacion electronica no esta activa para la empresa.", "BILLING_NOT_ENABLED");
            }
            NumberingResolution resolution = resolutions.findByIdAndCompanyId(doc.getResolutionId(), companyId)
                    .orElseThrow(() -> new InvalidOperationException("El documento no tiene resolucion de numeracion.", "BILLING_RESOLUTION_MISSING"));
            Company company = companies.findById(companyId).orElseThrow();
            ThirdParty customer = thirdParties.findById(doc.getCustomerId())
                    .filter(t -> t.getCompany() != null && companyId == t.getCompany().getId())
                    .orElseThrow(() -> new InvalidOperationException("Cliente no encontrado.", "BILLING_CUSTOMER_MISSING"));

            List<SalesDocumentLine> docLines = lines.findByCompanyIdAndDocumentIdOrderByLineNoAsc(companyId, doc.getId());
            Map<Long, List<SalesDocumentLineTax>> taxesByLine = docLines.isEmpty() ? Map.of()
                    : lineTaxes.findByCompanyIdAndLineIdIn(companyId, docLines.stream().map(SalesDocumentLine::getId).toList())
                    .stream().collect(Collectors.groupingBy(SalesDocumentLineTax::getLineId));
            Map<Long, String> productCodes = new HashMap<>();
            for (SalesDocumentLine l : docLines) {
                if (l.getProductId() != null) {
                    products.findByIdAndCompanyId(l.getProductId(), companyId).map(Product::getCode)
                            .ifPresent(code -> productCodes.put(l.getProductId(), code));
                }
            }
            List<Long> respIds = customerResponsibilities.findByCompanyIdAndThirdPartyId(companyId, customer.getId())
                    .stream().map(ThirdPartyFiscalResponsibility::getResponsibilityId).toList();
            List<String> levels = respIds.isEmpty() ? List.of()
                    : responsibilities.findAllById(respIds).stream().map(FiscalResponsibility::getCode).sorted().toList();

            // Notes: the CUDE uses the software PIN (no technical key) and refers to an invoice the DIAN accepted.
            boolean invoice = doc.getKind() == SalesDocumentKind.FV;
            SalesDocument referenced = null;
            if (!invoice) {
                referenced = doc.getReferencedDocumentId() == null ? null
                        : documents.findByIdAndCompanyId(doc.getReferencedDocumentId(), companyId).orElse(null);
                if (referenced == null || referenced.getStatus() != SalesDocumentStatus.ACCEPTED) {
                    throw new InvalidOperationException("La factura de referencia no esta aceptada por la DIAN.", "SALES_REFERENCE_NOT_ACCEPTED");
                }
            }
            var data = DianInvoiceMapper.map(new DianInvoiceMapper.Source(doc, docLines, taxesByLine, productCodes,
                    company, settings, resolution, customer, levels, credentials.softwarePin(),
                    invoice ? credentials.technicalKey(resolution) : null, referenced));
            DianInvoiceXmlBuilder.Result built = DianInvoiceXmlBuilder.build(data);
            DianSigningCredential cred = credentials.activeCredential();
            String signed = DianXmlSigner.sign(built.xml(), cred, OffsetDateTime.now(clock));
            if (!DianXmlSigner.verify(signed)) throw new IllegalStateException("La firma recien hecha no se pudo verificar.");

            LocalDateTime now = LocalDateTime.now(clock);
            long consecutive = fileCounter.next(companyId, now.getYear());
            String xmlName = DianFileNames.xmlName(doc.getKind(), company.getTaxId(), now.getYear(), consecutive);
            // Unique object name per signature (a rolled-back attempt may have left a file behind; Storage never overwrites).
            String path = BillingStoragePaths.document(companyId, now.getYear(), now.getMonthValue(), doc.getId(),
                    "firmado-" + System.currentTimeMillis() + "-" + xmlName);
            storage.put(companyId, path, signed.getBytes(StandardCharsets.UTF_8), "application/xml");

            BillingCertificate active = certificates.findFirstByCompanyIdAndStatus(companyId, BillingCertificateStatus.ACTIVE).orElseThrow();
            doc.setCufeCude(built.cufe());
            doc.setCertificateId(active.getId());
            doc.setXmlFileName(xmlName);
            doc.setSignedXmlObject(path);
            doc.setChannelUsed(BillingChannel.DIAN_DIRECT.name());
            return documents.save(doc);
        });
    }

    // ------------------------------------------------------------------ send

    public DianSubmission send(Long documentId) {
        long companyId = currentTenantId();
        Prepared p = tx.execute(status -> {
            SalesDocument doc = document(companyId, documentId);
            if (doc.getSignedXmlObject() == null) {
                throw new InvalidOperationException("El documento no esta firmado.", "BILLING_NOT_SIGNED");
            }
            if (doc.getStatus() == SalesDocumentStatus.ACCEPTED) {
                throw new InvalidOperationException("La DIAN ya acepto este documento.", "BILLING_ALREADY_ACCEPTED");
            }
            List<DianSubmission> previous = submissions.findByCompanyIdAndDocumentIdOrderByAttemptAsc(companyId, doc.getId());
            DianSubmission last = previous.isEmpty() ? null : previous.get(previous.size() - 1);
            return new Prepared(doc, settings(companyId), last);
        });
        SalesDocument doc = p.doc();
        boolean production = p.settings().getEnvironment() == BillingEnvironment.PRODUCCION;
        DianSigningCredential cred = credentials.activeCredential();
        DianSoapClient client = clients.client(production);

        // Idempotent resend: if the DIAN may already have the document, ask before sending again.
        if (p.last() != null && (p.last().getOutcome() == DianOutcome.TRANSPORT_ERROR
                || p.last().getOutcome() == DianOutcome.IN_PROCESS)) {
            DianSubmission check = call(companyId, doc, p.settings(), DianOperation.GET_STATUS, null,
                    () -> client.getStatus(cred, doc.getCufeCude()));
            if (check.getOutcome() == DianOutcome.ACCEPTED) return check;
        }

        byte[] xml = storage.get(companyId, doc.getSignedXmlObject());
        String zipName = "z" + doc.getXmlFileName().substring(2).replace(".xml", ".zip");
        byte[] zip = DianFileNames.zip(doc.getXmlFileName(), xml);
        if (production) {
            return call(companyId, doc, p.settings(), DianOperation.SEND_BILL, zipName, () -> client.sendBillSync(cred, zipName, zip));
        }
        if (p.settings().getTestSetId() == null || p.settings().getTestSetId().isBlank()) {
            // Habilitacion without a test set (the company's set was already accepted): each document is validated
            // on its own by the habilitacion web service (SendBillSync), without counting for any set.
            return call(companyId, doc, p.settings(), DianOperation.SEND_BILL, zipName, () -> client.sendBillSync(cred, zipName, zip));
        }
        return call(companyId, doc, p.settings(), DianOperation.SEND_TEST_SET, zipName,
                () -> client.sendTestSetAsync(cred, zipName, zip, p.settings().getTestSetId()));
    }

    /** Asks the result of the last asynchronous send (ZipKey). */
    public DianSubmission refreshStatus(Long documentId) {
        long companyId = currentTenantId();
        Prepared p = tx.execute(status -> {
            SalesDocument doc = document(companyId, documentId);
            DianSubmission withTrack = null;
            for (DianSubmission s : submissions.findByCompanyIdAndDocumentIdOrderByAttemptAsc(companyId, doc.getId())) {
                if (s.getTrackId() != null) withTrack = s;
            }
            if (withTrack == null) throw new InvalidOperationException("El documento no tiene envios pendientes de respuesta.", "BILLING_NO_TRACK_ID");
            return new Prepared(doc, settings(companyId), withTrack);
        });
        DianSigningCredential cred = credentials.activeCredential();
        DianSoapClient client = clients.client(p.settings().getEnvironment() == BillingEnvironment.PRODUCCION);
        String trackId = p.last().getTrackId();
        return call(companyId, p.doc(), p.settings(), DianOperation.GET_STATUS, null, () -> client.getStatusZip(cred, trackId));
    }

    public List<DianSubmission> submissions(Long documentId) {
        long companyId = currentTenantId();
        document(companyId, documentId);
        return submissions.findByCompanyIdAndDocumentIdOrderByAttemptAsc(companyId, documentId);
    }

    // ------------------------------------------------------------------ helpers

    private record Prepared(SalesDocument doc, BillingSettings settings, DianSubmission last) {}

    private interface DianCall {
        DianResponse run();
    }

    /** Calls the DIAN (outside any transaction) and records the attempt and its effect on the document. */
    private DianSubmission call(long companyId, SalesDocument doc, BillingSettings settings, DianOperation op,
                                String zipName, DianCall dianCall) {
        LocalDateTime sentAt = LocalDateTime.now(clock);
        long t0 = System.nanoTime();
        DianResponse r = null;
        DianOutcome outcome;
        String message = null;
        try {
            r = dianCall.run();
            outcome = outcome(op, r);
        } catch (DianServiceException e) {
            outcome = e.isTransport() ? DianOutcome.TRANSPORT_ERROR : DianOutcome.SERVICE_ERROR;
            message = e.getMessage();
        }
        int duration = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - t0) / 1_000_000);
        DianResponse response = r;
        DianOutcome finalOutcome = outcome;
        String finalMessage = message;
        return tx.execute(status -> {
            SalesDocument fresh = document(companyId, doc.getId());
            int attempt = submissions.maxAttempt(companyId, fresh.getId()) + 1;
            DianSubmission s = new DianSubmission();
            s.setCompanyId(companyId);
            s.setDocumentId(fresh.getId());
            s.setAttempt(attempt);
            s.setChannel(BillingChannel.DIAN_DIRECT);
            s.setEnvironment(settings.getEnvironment());
            s.setOperation(op);
            s.setZipName(zipName);
            s.setSentAt(sentAt);
            s.setDurationMs(duration);
            s.setOutcome(finalOutcome);
            if (response != null) {
                s.setTrackId(response.zipKey());
                s.setStatusCode(response.statusCode());
                s.setStatusMessage(cut(response.statusMessage() != null ? response.statusMessage() : response.statusDescription(), 1000));
                s.setErrorsText(response.errors().isEmpty() ? null : String.join("\n", response.errors()));
                String path = BillingStoragePaths.document(companyId, sentAt.getYear(), sentAt.getMonthValue(), fresh.getId(),
                        "respuesta-" + attempt + "-" + op.name().toLowerCase().replace('_', '-') + ".xml");
                storage.put(companyId, path, response.rawXml().getBytes(StandardCharsets.UTF_8), "application/xml");
                s.setResponseObject(path);
            } else {
                s.setStatusMessage(cut(finalMessage, 1000));
            }
            switch (finalOutcome) {
                case ACCEPTED -> {
                    fresh.setStatus(SalesDocumentStatus.ACCEPTED);
                    fresh.setDianValidatedAt(LocalDateTime.now(clock));
                }
                case REJECTED -> fresh.setStatus(SalesDocumentStatus.REJECTED);
                case IN_PROCESS -> fresh.setStatus(SalesDocumentStatus.SENT);
                default -> { /* no answer: the document keeps its state and is resent after asking the status */ }
            }
            documents.save(fresh);
            return submissions.save(s);
        });
    }

    static DianOutcome outcome(DianOperation op, DianResponse r) {
        if (op == DianOperation.SEND_TEST_SET) {
            return r.zipKey() != null && r.errors().isEmpty() ? DianOutcome.IN_PROCESS
                    : r.zipKey() == null ? DianOutcome.REJECTED : DianOutcome.IN_PROCESS;
        }
        if (r.accepted()) return DianOutcome.ACCEPTED;
        // A rejection always lists the rules that failed. IsValid=false WITHOUT rules is the service refusing the
        // request, not a validation of the document (e.g. 2026-12-29: StatusCode 2 "Set de prueba ... se encuentra
        // Aceptado": the test set is closed and the document was never validated) -> the document keeps its state.
        if (Boolean.FALSE.equals(r.valid()) && !"66".equals(r.statusCode())) {
            return r.errors().isEmpty() ? DianOutcome.SERVICE_ERROR : DianOutcome.REJECTED;
        }
        return DianOutcome.IN_PROCESS;
    }

    private SalesDocument document(long companyId, Long documentId) {
        return documents.findByIdAndCompanyId(documentId, companyId)
                .orElseThrow(() -> new InvalidOperationException("Documento no encontrado.", "BILLING_DOCUMENT_NOT_FOUND"));
    }

    private BillingSettings settings(long companyId) {
        return settingsRepository.findById(companyId).orElseThrow(() -> new InvalidOperationException(
                "La empresa no tiene configurada la facturacion electronica.", "BILLING_NOT_CONFIGURED"));
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
