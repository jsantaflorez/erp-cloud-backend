package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.enums.NumberingResolutionStatus;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.NumberingResolutionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * FE (V30, design 5.1): assigns the next number of a sales document when it
 * goes from DRAFT to ISSUED. Must run inside the transaction that freezes the
 * document (MANDATORY), so the number and the document commit together.
 *
 * - The ACTIVE resolution is read with SELECT ... FOR UPDATE: two documents
 *   issued at the same time never take the same number.
 * - A number once assigned is never returned to the range or reused.
 * - When the ACTIVE resolution runs out (next_no > range_to) or expires, it
 *   becomes EXHAUSTED/EXPIRED and, in the same transaction, a PENDING one valid
 *   today takes over (same prefix preferred). With no PENDING ready the
 *   issue stops with a clear error.
 */
@Service
@RequiredArgsConstructor
public class NumberingService {

    private final NumberingResolutionRepository resolutions;

    /** Result of an assignment: the resolution used, its prefix and the number taken. */
    public record Assignment(Long resolutionId, String prefix, long number) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Assignment assignNext(Long companyId, SalesDocumentKind kind, String prefix, LocalDate day) {
        String pfx = prefix == null || prefix.isBlank() ? defaultPrefix(companyId, kind) : prefix.trim();
        NumberingResolution r = resolutions.lockActive(companyId, kind, pfx).orElse(null);

        if (r != null && day.isAfter(r.getValidTo())) {
            retire(r, NumberingResolutionStatus.EXPIRED);
            r = null;
        } else if (r != null && r.getNextNo() > r.getRangeTo()) {
            retire(r, NumberingResolutionStatus.EXHAUSTED);
            r = null;
        }
        if (r == null) {
            r = promotePending(companyId, kind, pfx, day).orElseThrow(() -> new InvalidOperationException(
                    "No hay una resolucion de numeracion vigente para " + kind + (pfx.isEmpty() ? "" : " prefijo " + pfx)
                            + ". Registre la siguiente resolucion antes de emitir.",
                    "NUMBERING_RESOLUTION_EXHAUSTED"));
        }
        if (day.isBefore(r.getValidFrom())) {
            throw new InvalidOperationException(
                    "La resolucion de numeracion " + r.getPrefix() + " aun no esta vigente (desde " + r.getValidFrom() + ").",
                    "NUMBERING_RESOLUTION_NOT_YET_VALID");
        }

        long number = r.getNextNo();
        r.setNextNo(number + 1);
        if (number + 1 > r.getRangeTo()) {
            // Last number of the range: the next issue will promote the PENDING one.
            r.setStatus(NumberingResolutionStatus.EXHAUSTED);
        }
        resolutions.saveAndFlush(r);
        return new Assignment(r.getId(), r.getPrefix(), number);
    }

    /**
     * No prefix given (the usual case: one resolution per document kind): use the prefix of the only ACTIVE
     * resolution of that kind. With several ACTIVE ones (different prefixes) the user must choose; with none, ""
     * so the PENDING promotion can still take over.
     */
    private String defaultPrefix(Long companyId, SalesDocumentKind kind) {
        List<NumberingResolution> active = resolutions.findByCompanyIdAndDocKindAndStatusOrderByValidFromAscRangeFromAsc(
                companyId, kind, NumberingResolutionStatus.ACTIVE);
        if (active.size() > 1) {
            throw new InvalidOperationException("Hay varias resoluciones activas para " + kind + ": indique el prefijo.",
                    "NUMBERING_PREFIX_REQUIRED");
        }
        return active.isEmpty() ? "" : active.get(0).getPrefix();
    }

    private void retire(NumberingResolution r, NumberingResolutionStatus status) {
        r.setStatus(status);
        // Flush now: the unique index allows only one ACTIVE per company + kind + prefix.
        resolutions.saveAndFlush(r);
    }

    private Optional<NumberingResolution> promotePending(Long companyId, SalesDocumentKind kind, String prefix, LocalDate day) {
        List<NumberingResolution> pending = resolutions.lockPendingValidOn(companyId, kind, day);
        Optional<NumberingResolution> next = pending.stream()
                .filter(p -> p.getNextNo() <= p.getRangeTo())
                .min(Comparator.comparing((NumberingResolution p) -> !p.getPrefix().equals(prefix))
                        .thenComparing(NumberingResolution::getValidFrom)
                        .thenComparing(NumberingResolution::getRangeFrom));
        next.ifPresent(p -> {
            p.setStatus(NumberingResolutionStatus.ACTIVE);
            resolutions.saveAndFlush(p);
        });
        return next;
    }
}
