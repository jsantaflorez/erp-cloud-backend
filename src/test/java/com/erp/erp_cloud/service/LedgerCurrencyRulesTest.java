package com.erp.erp_cloud.service;

import com.erp.erp_cloud.entity.JournalEntryItem;
import com.erp.erp_cloud.exception.InvalidOperationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** C4 paso 2: currency rules of the single write path (LedgerPostingService). */
class LedgerCurrencyRulesTest {

    private static JournalEntryItem line(String currency, String debit, String amountFx, String rate) {
        JournalEntryItem item = new JournalEntryItem();
        item.setCurrency(currency);
        item.setDebit(new BigDecimal(debit));
        item.setCredit(BigDecimal.ZERO);
        item.setAmountFx(amountFx == null ? null : new BigDecimal(amountFx));
        item.setFxRate(rate == null ? null : new BigDecimal(rate));
        return item;
    }

    private static String code(Runnable r) {
        try {
            r.run();
            return null;
        } catch (InvalidOperationException ex) {
            return ex.getErrorCode();
        }
    }

    @Test
    @DisplayName("Una línea sin moneda queda en la moneda funcional")
    void emptyCurrencyBecomesFunctional() {
        JournalEntryItem item = line(null, "1000.00", null, null);
        LedgerPostingService.requireCurrencyConsistency(List.of(item), "COP");
        assertThat(item.getCurrency()).isEqualTo("COP");
    }

    @Test
    @DisplayName("En USD: valor en pesos = valor en dólares x tasa (con 1 centavo de tolerancia)")
    void foreignLineMustMatchAmountTimesRate() {
        JournalEntryItem ok = line("usd", "4012500.00", "1000.00", "4012.50");
        LedgerPostingService.requireCurrencyConsistency(List.of(ok), "COP");
        assertThat(ok.getCurrency()).isEqualTo("USD");

        LedgerPostingService.requireCurrencyConsistency(List.of(line("USD", "4012500.01", "1000.00", "4012.50")), "COP");

        assertThat(code(() -> LedgerPostingService.requireCurrencyConsistency(
                List.of(line("USD", "4000000.00", "1000.00", "4012.50")), "COP"))).isEqualTo("FX_AMOUNT_MISMATCH");
    }

    @Test
    @DisplayName("En USD exige valor en divisa y tasa; en COP no los admite; moneda inválida se rechaza")
    void requiredAndForbiddenFields() {
        assertThat(code(() -> LedgerPostingService.requireCurrencyConsistency(
                List.of(line("USD", "100.00", null, "4000")), "COP"))).isEqualTo("FX_AMOUNT_AND_RATE_REQUIRED");
        assertThat(code(() -> LedgerPostingService.requireCurrencyConsistency(
                List.of(line("COP", "100.00", "100.00", "1")), "COP"))).isEqualTo("FX_NOT_ALLOWED_IN_FUNCTIONAL_CURRENCY");
        assertThat(code(() -> LedgerPostingService.requireCurrencyConsistency(
                List.of(line("XYZ", "100.00", null, null)), "COP"))).isEqualTo("INVALID_CURRENCY");
    }
}
