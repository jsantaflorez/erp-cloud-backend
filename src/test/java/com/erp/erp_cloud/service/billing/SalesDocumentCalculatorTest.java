package com.erp.erp_cloud.service.billing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SalesDocumentCalculatorTest {

    private static BigDecimal d(String v) { return new BigDecimal(v); }

    private static SalesDocumentCalculator.TaxInput iva(String rate) {
        return new SalesDocumentCalculator.TaxInput(1L, "01", d(rate));
    }

    @Test
    @DisplayName("Línea con IVA 19 %: valor, impuesto y total redondeados a 2 decimales")
    void oneLineWithVat() {
        var r = SalesDocumentCalculator.calculate(List.of(
                new SalesDocumentCalculator.LineInput(d("3"), d("33333.333333"), null, List.of(iva("19.0000")))));
        assertThat(r.lineExtensionAmount()).isEqualByComparingTo("100000.00");
        assertThat(r.taxTotal()).isEqualByComparingTo("19000.00");
        assertThat(r.taxExclusiveAmount()).isEqualByComparingTo("100000.00");
        assertThat(r.payableAmount()).isEqualByComparingTo("119000.00");
    }

    @Test
    @DisplayName("Los totales son la suma de las líneas (no se recalcula el impuesto sobre el total)")
    void totalsAreSumOfLines() {
        // 3 líneas de 0,04 con IVA 19 %: 0,0076 redondea a 0,01 por línea -> 0,03 en total.
        // Sobre el total (0,12 x 19 %) daría 0,02: por eso los totales salen de sumar las líneas.
        var line = new SalesDocumentCalculator.LineInput(d("1"), d("0.04"), null, List.of(iva("19")));
        var r = SalesDocumentCalculator.calculate(List.of(line, line, line));
        assertThat(r.lineExtensionAmount()).isEqualByComparingTo("0.12");
        assertThat(r.taxTotal()).isEqualByComparingTo("0.03");
        assertThat(r.payableAmount()).isEqualByComparingTo("0.15");
    }

    @Test
    @DisplayName("Línea excluida (sin impuesto) no entra en la base gravable")
    void untaxedLineNotInTaxableBase() {
        var r = SalesDocumentCalculator.calculate(List.of(
                new SalesDocumentCalculator.LineInput(d("1"), d("50000"), null, List.of(iva("19"))),
                new SalesDocumentCalculator.LineInput(d("2"), d("10000"), null, List.of())));
        assertThat(r.lineExtensionAmount()).isEqualByComparingTo("70000.00");
        assertThat(r.taxExclusiveAmount()).isEqualByComparingTo("50000.00");
        assertThat(r.taxTotal()).isEqualByComparingTo("9500.00");
        assertThat(r.payableAmount()).isEqualByComparingTo("79500.00");
    }

    @Test
    @DisplayName("El descuento de línea baja la base del impuesto; no puede superar el valor de la línea")
    void lineDiscount() {
        var r = SalesDocumentCalculator.calculate(List.of(
                new SalesDocumentCalculator.LineInput(d("1"), d("100000"), d("10000"), List.of(iva("19")))));
        assertThat(r.lineExtensionAmount()).isEqualByComparingTo("90000.00");
        assertThat(r.taxTotal()).isEqualByComparingTo("17100.00");
        assertThatThrownBy(() -> SalesDocumentCalculator.calculate(List.of(
                new SalesDocumentCalculator.LineInput(d("1"), d("100"), d("101"), List.of()))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
