package com.erp.erp_cloud.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Activacion por paquetes (V28): which codes a list of prefixes leaves active. */
class ChartActivationServiceTest {

    private static final Set<String> PLAN = Set.of(
            "1", "11", "1105", "110505", "1110", "111005", "11100501",
            "4", "41", "4135", "413505", "4140", "414005", "4175", "417505",
            "3", "31", "3105", "310505", "3130", "313005");

    @Test
    @DisplayName("Un prefijo activa la cuenta, sus subcuentas y sus padres; lo demas queda inactivo")
    void prefixActivatesSubtreeAndParents() {
        Set<String> active = ChartActivationService.activeCodes(PLAN, List.of("4135", "1110"));

        assertThat(active).containsExactlyInAnyOrder(
                "4", "41", "4135", "413505",
                "1", "11", "1110", "111005", "11100501");
        assertThat(active).doesNotContain("4140", "414005", "1105", "3105");
    }

    @Test
    @DisplayName("Un prefijo de grupo (dos digitos) activa todo el grupo")
    void groupPrefixActivatesWholeGroup() {
        Set<String> active = ChartActivationService.activeCodes(PLAN, List.of("31"));

        assertThat(active).containsExactlyInAnyOrder("3", "31", "3105", "310505", "3130", "313005");
    }

    @Test
    @DisplayName("Un prefijo que no existe en el plan no activa nada")
    void unknownPrefixActivatesNothing() {
        assertThat(ChartActivationService.activeCodes(PLAN, List.of("9999"))).isEmpty();
    }
}
