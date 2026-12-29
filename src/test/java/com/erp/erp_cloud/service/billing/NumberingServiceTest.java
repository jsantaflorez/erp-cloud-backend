package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.enums.NumberingResolutionStatus;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.NumberingResolutionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NumberingServiceTest {

    private static final Long CO = 1L;
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 15);

    private final NumberingResolutionRepository repo = mock(NumberingResolutionRepository.class);
    private final NumberingService service = new NumberingService(repo);

    private NumberingResolution res(long id, String prefix, long from, long to, long next, NumberingResolutionStatus status) {
        NumberingResolution r = new NumberingResolution();
        r.setId(id);
        r.setCompanyId(CO);
        r.setDocKind(SalesDocumentKind.FV);
        r.setPrefix(prefix);
        r.setRangeFrom(from);
        r.setRangeTo(to);
        r.setNextNo(next);
        r.setValidFrom(LocalDate.of(2026, 1, 1));
        r.setValidTo(LocalDate.of(2027, 12, 31));
        r.setStatus(status);
        return r;
    }

    @Test
    @DisplayName("Toma next_no de la resolución activa y lo incrementa")
    void takesNextNumber() {
        NumberingResolution active = res(10, "FE", 1, 100, 7, NumberingResolutionStatus.ACTIVE);
        when(repo.lockActive(CO, SalesDocumentKind.FV, "FE")).thenReturn(Optional.of(active));
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        NumberingService.Assignment a = service.assignNext(CO, SalesDocumentKind.FV, "FE", TODAY);

        assertThat(a.number()).isEqualTo(7);
        assertThat(a.prefix()).isEqualTo("FE");
        assertThat(active.getNextNo()).isEqualTo(8);
        assertThat(active.getStatus()).isEqualTo(NumberingResolutionStatus.ACTIVE);
    }

    @Test
    @DisplayName("Al dar el último número del rango la resolución queda EXHAUSTED")
    void lastNumberExhausts() {
        NumberingResolution active = res(10, "FE", 1, 100, 100, NumberingResolutionStatus.ACTIVE);
        when(repo.lockActive(CO, SalesDocumentKind.FV, "FE")).thenReturn(Optional.of(active));
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        assertThat(service.assignNext(CO, SalesDocumentKind.FV, "FE", TODAY).number()).isEqualTo(100);
        assertThat(active.getStatus()).isEqualTo(NumberingResolutionStatus.EXHAUSTED);
    }

    @Test
    @DisplayName("Sin activa, la PENDING vigente del mismo prefijo toma el relevo")
    void pendingTakesOver() {
        NumberingResolution otherPrefix = res(21, "FX", 1, 100, 1, NumberingResolutionStatus.PENDING);
        NumberingResolution samePrefix = res(22, "FE", 101, 200, 101, NumberingResolutionStatus.PENDING);
        when(repo.lockActive(CO, SalesDocumentKind.FV, "FE")).thenReturn(Optional.empty());
        when(repo.lockPendingValidOn(CO, SalesDocumentKind.FV, TODAY)).thenReturn(List.of(otherPrefix, samePrefix));
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        NumberingService.Assignment a = service.assignNext(CO, SalesDocumentKind.FV, "FE", TODAY);

        assertThat(a.resolutionId()).isEqualTo(22);
        assertThat(a.number()).isEqualTo(101);
        assertThat(samePrefix.getStatus()).isEqualTo(NumberingResolutionStatus.ACTIVE);
        assertThat(otherPrefix.getStatus()).isEqualTo(NumberingResolutionStatus.PENDING);
    }

    @Test
    @DisplayName("Una activa vencida pasa a EXPIRED y entra la PENDING")
    void expiredIsRetired() {
        NumberingResolution old = res(10, "FE", 1, 100, 50, NumberingResolutionStatus.ACTIVE);
        old.setValidTo(LocalDate.of(2026, 12, 31));
        NumberingResolution next = res(11, "FE", 101, 200, 101, NumberingResolutionStatus.PENDING);
        when(repo.lockActive(CO, SalesDocumentKind.FV, "FE")).thenReturn(Optional.of(old));
        when(repo.lockPendingValidOn(CO, SalesDocumentKind.FV, TODAY)).thenReturn(List.of(next));
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        assertThat(service.assignNext(CO, SalesDocumentKind.FV, "FE", TODAY).number()).isEqualTo(101);
        assertThat(old.getStatus()).isEqualTo(NumberingResolutionStatus.EXPIRED);
        assertThat(old.getNextNo()).isEqualTo(50);
    }

    @Test
    @DisplayName("Sin activa ni PENDING vigente, la emisión se detiene con un error claro")
    void noResolutionStops() {
        when(repo.lockActive(CO, SalesDocumentKind.FV, "FE")).thenReturn(Optional.empty());
        when(repo.lockPendingValidOn(CO, SalesDocumentKind.FV, TODAY)).thenReturn(List.of());

        assertThatThrownBy(() -> service.assignNext(CO, SalesDocumentKind.FV, "FE", TODAY))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("No hay una resolucion");
    }

    @Test
    @DisplayName("Sin prefijo usa la única resolución activa del tipo (p. ej. SETP)")
    void blankPrefixUsesTheOnlyActive() {
        NumberingResolution active = res(10, "SETP", 990000000L, 995000000L, 990000000L, NumberingResolutionStatus.ACTIVE);
        when(repo.findByCompanyIdAndDocKindAndStatusOrderByValidFromAscRangeFromAsc(CO, SalesDocumentKind.FV, NumberingResolutionStatus.ACTIVE))
                .thenReturn(List.of(active));
        when(repo.lockActive(CO, SalesDocumentKind.FV, "SETP")).thenReturn(Optional.of(active));
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        NumberingService.Assignment a = service.assignNext(CO, SalesDocumentKind.FV, "", TODAY);

        assertThat(a.prefix()).isEqualTo("SETP");
        assertThat(a.number()).isEqualTo(990000000L);
    }

    @Test
    @DisplayName("Sin prefijo y con varias activas, pide el prefijo")
    void blankPrefixWithSeveralActiveAsksForIt() {
        when(repo.findByCompanyIdAndDocKindAndStatusOrderByValidFromAscRangeFromAsc(CO, SalesDocumentKind.FV, NumberingResolutionStatus.ACTIVE))
                .thenReturn(List.of(res(1, "A", 1, 10, 1, NumberingResolutionStatus.ACTIVE), res(2, "B", 1, 10, 1, NumberingResolutionStatus.ACTIVE)));

        assertThatThrownBy(() -> service.assignNext(CO, SalesDocumentKind.FV, null, TODAY))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("indique el prefijo");
    }
}
