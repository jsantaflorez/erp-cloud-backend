package com.erp.erp_cloud.service.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * FE paso 4: pure calculation of a sales document (no database, no DIAN).
 *
 * Rules (design, section 3 and approval of 2026-12-23):
 *  - line value = round(quantity x unit price, 2) - line discount (never below zero);
 *  - each tax of a line = round(line value x rate / 100, 2), HALF_UP;
 *  - document totals are the SUM of the lines, never recalculated on the total, so
 *    they match what the DIAN validates;
 *  - tax-exclusive amount = sum of the values of the lines that carry at least one tax;
 *  - payable = lines + taxes (global allowances/charges stay 0 in this phase).
 */
public final class SalesDocumentCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private SalesDocumentCalculator() {
    }

    public record TaxInput(Long taxId, String dianTaxCode, BigDecimal ratePercent) {}

    public record LineInput(BigDecimal quantity, BigDecimal unitPrice, BigDecimal discount, List<TaxInput> taxes) {}

    public record TaxResult(Long taxId, String dianTaxCode, BigDecimal ratePercent, BigDecimal taxableAmount, BigDecimal taxAmount) {}

    public record LineResult(BigDecimal lineExtensionAmount, List<TaxResult> taxes) {}

    public record Result(List<LineResult> lines, BigDecimal lineExtensionAmount, BigDecimal taxExclusiveAmount,
                         BigDecimal taxTotal, BigDecimal allowanceTotal, BigDecimal chargeTotal, BigDecimal payableAmount) {}

    public static Result calculate(List<LineInput> lines) {
        List<LineResult> out = new ArrayList<>();
        BigDecimal lineSum = BigDecimal.ZERO.setScale(2);
        BigDecimal taxedBase = BigDecimal.ZERO.setScale(2);
        BigDecimal taxSum = BigDecimal.ZERO.setScale(2);
        for (LineInput l : lines) {
            BigDecimal gross = l.quantity().multiply(l.unitPrice()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal discount = l.discount() == null ? BigDecimal.ZERO : l.discount().setScale(2, RoundingMode.HALF_UP);
            if (discount.compareTo(gross) > 0) {
                throw new IllegalArgumentException("El descuento de una linea no puede superar su valor");
            }
            BigDecimal value = gross.subtract(discount);
            List<TaxResult> taxes = new ArrayList<>();
            for (TaxInput t : l.taxes() == null ? List.<TaxInput>of() : l.taxes()) {
                BigDecimal amount = value.multiply(t.ratePercent()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
                taxes.add(new TaxResult(t.taxId(), t.dianTaxCode(), t.ratePercent(), value, amount));
                taxSum = taxSum.add(amount);
            }
            if (!taxes.isEmpty()) {
                taxedBase = taxedBase.add(value);
            }
            lineSum = lineSum.add(value);
            out.add(new LineResult(value, taxes));
        }
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        return new Result(out, lineSum, taxedBase, taxSum, zero, zero, lineSum.add(taxSum));
    }
}
