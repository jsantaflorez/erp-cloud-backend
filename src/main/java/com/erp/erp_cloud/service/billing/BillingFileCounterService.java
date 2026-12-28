package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.BillingFileCounter;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.BillingFileCounterRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * FE (V31): consecutive of files sent to the DIAN (Anexo 6.5.7), per company and year, under a row lock like the
 * invoice numbering. Runs inside the caller's transaction (the one that signs the document), so a number taken by a
 * transaction that rolls back is reused instead of leaving a gap.
 */
@Service
@RequiredArgsConstructor
public class BillingFileCounterService {

    static final long MAX = 0xFFFFFFFFL;

    private final BillingFileCounterRepository counters;

    @Transactional(propagation = Propagation.MANDATORY)
    public long next(long companyId, int year) {
        counters.createIfMissing(companyId, year);
        BillingFileCounter c = counters.lock(companyId, year)
                .orElseThrow(() -> new IllegalStateException("Consecutivo de archivos no disponible."));
        long value = c.getNextValue();
        if (value > MAX) {
            throw new InvalidOperationException("Se agoto el consecutivo de archivos de la DIAN del ano " + year + ".",
                    "BILLING_FILE_COUNTER_EXHAUSTED");
        }
        c.setNextValue(value + 1);
        return value;
    }
}
