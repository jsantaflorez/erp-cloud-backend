package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.entity.SalesDocumentLine;
import com.erp.erp_cloud.entity.SalesDocumentLineTax;
import com.erp.erp_cloud.entity.SalesDocumentWithholding;
import com.erp.erp_cloud.entity.ThirdParty;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.NumberingResolutionRepository;
import com.erp.erp_cloud.repository.SalesDocumentLineRepository;
import com.erp.erp_cloud.repository.SalesDocumentLineTaxRepository;
import com.erp.erp_cloud.repository.SalesDocumentRepository;
import com.erp.erp_cloud.repository.SalesDocumentWithholdingRepository;
import com.erp.erp_cloud.repository.ThirdPartyRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import com.github.mustachejava.DefaultMustacheFactory;
import com.github.mustachejava.Mustache;
import com.github.mustachejava.MustacheFactory;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * FE paso 7 (2026-12-24): graphic representation (PDF) of a sales document, with
 * the QR and the CUFE/CUDE once the document has them. A DRAFT prints with a
 * "BORRADOR - SIN VALIDEZ" watermark. Same engine as the withholding
 * certificates (Mustache + openhtmltopdf, CSS 2.1 only); only inline data: URIs
 * (logo, QR) are resolved, any other resource is dropped (no SSRF).
 */
@Service
@RequiredArgsConstructor
public class SalesDocumentPdfService extends TenantAwareService {

    private static final MustacheFactory MUSTACHE = new DefaultMustacheFactory();
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy hh:mm a");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String QR_URL_HAB = "https://catalogo-vpfe-hab.dian.gov.co/document/searchqr?documentkey=";
    private static final String QR_URL_PROD = "https://catalogo-vpfe.dian.gov.co/document/searchqr?documentkey=";

    private final SalesDocumentRepository documents;
    private final SalesDocumentLineRepository lines;
    private final SalesDocumentLineTaxRepository lineTaxes;
    private final SalesDocumentWithholdingRepository withholdings;
    private final ThirdPartyRepository thirdParties;
    private final NumberingResolutionRepository resolutions;

    @Value("${app.billing.software-name:ZORU}")
    private String softwareName = "ZORU";

    @Value("${app.billing.software-maker:SIEWIN S.A.S.}")
    private String softwareMaker = "SIEWIN S.A.S.";

    @Value("${app.billing.dian-production:false}")
    private boolean dianProduction = false;

    @Transactional(readOnly = true)
    public byte[] pdf(Long documentId) {
        return render(html(documentId));
    }

    @Transactional(readOnly = true)
    public String html(Long documentId) {
        Long companyId = currentTenantId();
        Company company = currentCompany();
        SalesDocument doc = documents.findByIdAndCompanyId(documentId, companyId)
                .orElseThrow(() -> new InvalidOperationException("Documento no encontrado.", "SALES_DOCUMENT_NOT_FOUND"));
        ThirdParty customer = thirdParties.findById(doc.getCustomerId())
                .filter(tp -> companyId.equals(tp.getCompany().getId()))
                .orElseThrow(() -> new InvalidOperationException("Cliente no encontrado.", "SALES_CUSTOMER_NOT_FOUND"));
        List<SalesDocumentLine> docLines = lines.findByCompanyIdAndDocumentIdOrderByLineNoAsc(companyId, documentId);
        Map<Long, List<SalesDocumentLineTax>> taxesByLine = docLines.isEmpty() ? Map.of()
                : lineTaxes.findByCompanyIdAndLineIdIn(companyId, docLines.stream().map(SalesDocumentLine::getId).toList())
                .stream().collect(Collectors.groupingBy(SalesDocumentLineTax::getLineId));
        boolean draft = doc.getStatus() == SalesDocumentStatus.DRAFT;

        Map<String, Object> m = new HashMap<>();
        m.put("draft", draft);
        m.put("doc_title", title(doc.getKind()));
        m.put("doc_title_lower", title(doc.getKind()).toLowerCase());
        m.put("doc_number", draft ? "" : doc.getPrefix() + doc.getNumber());
        m.put("issue_at", doc.getIssueAt() == null ? "Sin emitir" : doc.getIssueAt().format(DATE_TIME));
        m.put("due_date", doc.getDueDate() == null ? null : doc.getDueDate().format(DATE));
        m.put("payment_form", "2".equals(doc.getPaymentForm()) ? "Crédito" : "Contado");
        m.put("payment_means", paymentMeans(doc.getPaymentMeansCode()));

        m.put("has_logo", company.getLogoDataUrl() != null && !company.getLogoDataUrl().isBlank());
        m.put("company_logo", company.getLogoDataUrl());
        m.put("company_name", company.getLegalName());
        m.put("company_trade_name", blankToNull(company.getTradeName()));
        m.put("company_nit", company.getTaxId() + (company.getVerificationDigit() == null ? "" : "-" + company.getVerificationDigit()));
        m.put("company_address", blankToNull(company.getAddress()));
        m.put("company_city", company.getCity() == null ? "" : company.getCity().getName());
        m.put("company_phone", blankToNull(company.getPhone()));
        m.put("company_email", blankToNull(company.getEmail()));

        if (doc.getResolutionId() != null && doc.getKind() == SalesDocumentKind.FV) {
            resolutions.findByIdAndCompanyId(doc.getResolutionId(), companyId).ifPresent(r -> m.put("resolution_text", resolutionText(r)));
        }

        m.put("customer_name", customer.getLegalDisplayName());
        m.put("customer_id", customer.getDocumentType() + " " + customer.getDocumentNumber()
                // The DV only exists for a NIT; a cedula with a DV stored by mistake prints without it.
                + (customer.getVerificationDigit() == null || customer.getDocumentType() != com.erp.erp_cloud.enums.IdentificationDocumentType.NIT
                        ? "" : "-" + customer.getVerificationDigit()));
        m.put("customer_address", blankToNull(customer.getAddress()));
        m.put("customer_city", customer.getCity() == null ? "" : customer.getCity().getName());
        String customerEmail = blankToNull(customer.getBillingEmail()) != null ? customer.getBillingEmail() : blankToNull(customer.getEmail());
        m.put("customer_email", customerEmail);

        if (doc.getReferencedDocumentId() != null) {
            documents.findByIdAndCompanyId(doc.getReferencedDocumentId(), companyId).ifPresent(ref -> m.put("reference_text",
                    "Factura " + ref.getPrefix() + ref.getNumber()
                            + (ref.getCufeCude() == null ? "" : " · CUFE " + ref.getCufeCude())
                            + (doc.getCorrectionConceptCode() == null ? "" : " · Concepto " + doc.getCorrectionConceptCode())));
        }

        List<Map<String, Object>> lineRows = new ArrayList<>();
        Map<String, BigDecimal[]> groups = new LinkedHashMap<>();
        for (SalesDocumentLine l : docLines) {
            List<SalesDocumentLineTax> lt = taxesByLine.getOrDefault(l.getId(), List.of());
            Map<String, Object> row = new HashMap<>();
            row.put("no", l.getLineNo());
            row.put("description", l.getDescription());
            row.put("quantity", qty(l.getQuantity()));
            row.put("unit", l.getUnitCode());
            row.put("unit_price", money(l.getUnitPrice()));
            row.put("discount", l.getDiscountAmount().signum() == 0 ? "" : money(l.getDiscountAmount()));
            row.put("tax_rates", lt.stream().map(t -> qty(t.getRate())).collect(Collectors.joining(" + ")));
            row.put("value", money(l.getLineExtensionAmount()));
            lineRows.add(row);
            for (SalesDocumentLineTax t : lt) {
                String key = taxName(t.getDianTaxCode()) + "|" + qty(t.getRate());
                groups.computeIfAbsent(key, k -> new BigDecimal[]{BigDecimal.ZERO})[0] =
                        groups.get(key)[0].add(t.getTaxAmount());
            }
        }
        m.put("lines", lineRows);
        List<Map<String, Object>> taxGroups = new ArrayList<>();
        groups.forEach((k, v) -> {
            String[] p = k.split("\\|");
            taxGroups.add(Map.of("name", p[0], "rate", p[1], "amount", money(v[0])));
        });
        m.put("tax_groups", taxGroups);
        m.put("subtotal", money(doc.getLineExtensionAmount()));
        m.put("taxable_base", money(doc.getTaxExclusiveAmount()));
        m.put("total", money(doc.getPayableAmount()));

        List<Map<String, Object>> whRows = new ArrayList<>();
        for (SalesDocumentWithholding w : withholdings.findByCompanyIdAndDocumentId(companyId, documentId)) {
            whRows.add(Map.of("name", w.getWithholdingType().name(), "base", money(w.getTaxableAmount()),
                    "rate", qty(w.getRate()), "amount", money(w.getAmount())));
        }
        m.put("withholdings", whRows);
        m.put("has_withholdings", !whRows.isEmpty());
        m.put("notes", blankToNull(doc.getNotes()));

        m.put("cufe_label", doc.getKind() == SalesDocumentKind.FV ? "CUFE" : "CUDE");
        m.put("cufe", doc.getCufeCude() == null ? "Pendiente de validación DIAN" : doc.getCufeCude());
        if (!draft && doc.getCufeCude() != null) {
            m.put("qr_image", qrDataUri(qrContent(doc, company, customer)));
        }
        m.put("software_name", softwareName);
        m.put("software_maker", softwareMaker);

        try (Reader r = new InputStreamReader(
                getClass().getResourceAsStream("/templates/billing/sales-document.html"), StandardCharsets.UTF_8)) {
            Mustache mustache = MUSTACHE.compile(r, "sales-document");
            StringWriter w = new StringWriter();
            mustache.execute(w, m).flush();
            return w.toString();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo armar la representación gráfica.", e);
        }
    }

    byte[] render(String html) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.useUriResolver((base, uri) -> uri != null && uri.regionMatches(true, 0, "data:", 0, 5) ? uri : null);
            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("No se pudo generar el PDF del documento.", e);
        }
    }

    /** QR content of Anexo 1.9 (same lines the DIAN validator reads). */
    String qrContent(SalesDocument doc, Company company, ThirdParty customer) {
        BigDecimal iva = BigDecimal.ZERO;
        BigDecimal others = BigDecimal.ZERO;
        for (SalesDocumentLine l : lines.findByCompanyIdAndDocumentIdOrderByLineNoAsc(doc.getCompanyId(), doc.getId())) {
            for (SalesDocumentLineTax t : lineTaxes.findByCompanyIdAndLineIdIn(doc.getCompanyId(), List.of(l.getId()))) {
                if ("01".equals(t.getDianTaxCode())) iva = iva.add(t.getTaxAmount());
                else others = others.add(t.getTaxAmount());
            }
        }
        String hour = doc.getIssueAt().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "-05:00";
        return "NumFac=" + doc.getPrefix() + doc.getNumber()
                + "\nFecFac=" + doc.getIssueAt().toLocalDate()
                + "\nHorFac=" + hour
                + "\nNitFac=" + company.getTaxId()
                + "\nDocAdq=" + customer.getDocumentNumber()
                + "\nValFac=" + plain(doc.getLineExtensionAmount())
                + "\nValIva=" + plain(iva)
                + "\nValOtroIm=" + plain(others)
                + "\nValTolFac=" + plain(doc.getPayableAmount())
                + "\nCUFE=" + doc.getCufeCude()
                + "\nQRCode=" + (dianProduction ? QR_URL_PROD : QR_URL_HAB) + doc.getCufeCude();
    }

    static String qrDataUri(String content) {
        try {
            BitMatrix bm = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 300, 300,
                    Map.of(EncodeHintType.CHARACTER_SET, "UTF-8", EncodeHintType.MARGIN, 1));
            BufferedImage img = new BufferedImage(bm.getWidth(), bm.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < bm.getWidth(); x++) {
                for (int y = 0; y < bm.getHeight(); y++) {
                    img.setRGB(x, y, bm.get(x, y) ? 0x000000 : 0xFFFFFF);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (WriterException | IOException e) {
            throw new IllegalStateException("No se pudo generar el código QR.", e);
        }
    }

    private static String resolutionText(NumberingResolution r) {
        return "Resolución DIAN No. " + (r.getResolutionNumber() == null ? "-" : r.getResolutionNumber())
                + (r.getResolutionDate() == null ? "" : " del " + r.getResolutionDate().format(DATE))
                + " · Prefijo " + r.getPrefix() + " · Numeración del " + r.getRangeFrom() + " al " + r.getRangeTo()
                + " · Vigencia del " + r.getValidFrom().format(DATE) + " al " + r.getValidTo().format(DATE);
    }

    private static String title(SalesDocumentKind kind) {
        return switch (kind) {
            case NC -> "NOTA CRÉDITO ELECTRÓNICA";
            case ND -> "NOTA DÉBITO ELECTRÓNICA";
            default -> "FACTURA ELECTRÓNICA DE VENTA";
        };
    }

    private static String paymentMeans(String code) {
        return switch (code == null ? "" : code) {
            case "10" -> "Efectivo";
            case "42" -> "Consignación bancaria";
            case "47" -> "Transferencia bancaria";
            case "48" -> "Tarjeta crédito";
            case "49" -> "Tarjeta débito";
            case "20" -> "Cheque";
            default -> code;
        };
    }

    private static String taxName(String dianCode) {
        return switch (dianCode) {
            case "01" -> "IVA";
            case "04" -> "INC";
            case "03" -> "ICA";
            default -> "Impuesto " + dianCode;
        };
    }

    static String money(BigDecimal v) {
        DecimalFormatSymbols s = new DecimalFormatSymbols();
        s.setGroupingSeparator('.');
        s.setDecimalSeparator(',');
        return "$ " + new DecimalFormat("#,##0.00", s).format(v == null ? BigDecimal.ZERO : v.setScale(2, RoundingMode.HALF_UP));
    }

    static String qty(BigDecimal v) {
        if (v == null) return "";
        String p = v.stripTrailingZeros().toPlainString();
        return p.replace('.', ',');
    }

    private static String plain(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
