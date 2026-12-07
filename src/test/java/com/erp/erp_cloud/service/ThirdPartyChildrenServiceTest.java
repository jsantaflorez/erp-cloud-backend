package com.erp.erp_cloud.service;

import com.erp.erp_cloud.dto.ThirdPartyAddressDTO;
import com.erp.erp_cloud.dto.ThirdPartyRequest;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.FiscalResponsibility;
import com.erp.erp_cloud.entity.ThirdParty;
import com.erp.erp_cloud.entity.ThirdPartyAddress;
import com.erp.erp_cloud.entity.ThirdPartyRoleAssignment;
import com.erp.erp_cloud.enums.ThirdPartyAddressType;
import com.erp.erp_cloud.enums.ThirdPartyRole;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.CityRepository;
import com.erp.erp_cloud.repository.FiscalResponsibilityRepository;
import com.erp.erp_cloud.repository.ThirdPartyAddressRepository;
import com.erp.erp_cloud.repository.ThirdPartyFiscalResponsibilityRepository;
import com.erp.erp_cloud.repository.ThirdPartyRoleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** C7 paso 2: rules of roles, RUT responsibilities and addresses. */
class ThirdPartyChildrenServiceTest {

    private static final Long COMPANY = 1L;
    private static final Long TP = 10L;

    private ThirdPartyRoleRepository roles;
    private ThirdPartyFiscalResponsibilityRepository tpResp;
    private FiscalResponsibilityRepository catalog;
    private ThirdPartyAddressRepository addresses;
    private CityRepository cities;
    private ThirdPartyChildrenService service;
    private ThirdParty tp;

    @BeforeEach
    void setUp() {
        roles = mock(ThirdPartyRoleRepository.class);
        tpResp = mock(ThirdPartyFiscalResponsibilityRepository.class);
        catalog = mock(FiscalResponsibilityRepository.class);
        addresses = mock(ThirdPartyAddressRepository.class);
        cities = mock(CityRepository.class);
        service = new ThirdPartyChildrenService(roles, tpResp, catalog, addresses, cities);

        tp = new ThirdParty();
        tp.setId(TP);
        tp.setAddress("CALLE 1");
        tp.setCity(mock(City.class)); // no country -> Colombia
        when(addresses.findByCompanyIdAndThirdPartyIdAndAddressType(anyLong(), anyLong(), any()))
                .thenReturn(Optional.empty());
        // Built first: stubbing the mocks inside thenReturn() is an unfinished stubbing.
        List<FiscalResponsibility> colombia = List.of(resp(1L, "O-13"), resp(2L, "O-15"), resp(5L, "R-99-PN"));
        when(catalog.findByCountryIso2AndActiveTrueOrderByCode("CO")).thenReturn(colombia);
    }

    private static FiscalResponsibility resp(Long id, String code) {
        FiscalResponsibility f = mock(FiscalResponsibility.class);
        when(f.getId()).thenReturn(id);
        when(f.getCode()).thenReturn(code);
        return f;
    }

    @Test
    @DisplayName("Siempre guarda la dirección principal con la dirección y ciudad del tercero")
    void savesMainAddress() {
        service.save(COMPANY, tp, null);
        ArgumentCaptor<ThirdPartyAddress> saved = ArgumentCaptor.forClass(ThirdPartyAddress.class);
        verify(addresses).save(saved.capture());
        assertThat(saved.getValue().getAddressType()).isEqualTo(ThirdPartyAddressType.MAIN);
        assertThat(saved.getValue().getAddress()).isEqualTo("CALLE 1");
        assertThat(saved.getValue().getCity()).isSameAs(tp.getCity());
    }

    @Test
    @DisplayName("Roles: agrega los nuevos y quita los que ya no vienen")
    void rolesDiff() {
        when(roles.findByCompanyIdAndThirdPartyId(COMPANY, TP))
                .thenReturn(List.of(new ThirdPartyRoleAssignment(COMPANY, TP, ThirdPartyRole.CUSTOMER)));
        ThirdPartyRequest req = new ThirdPartyRequest();
        req.setRoles(List.of(ThirdPartyRole.SUPPLIER));
        service.save(COMPANY, tp, req);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ThirdPartyRoleAssignment>> removed = ArgumentCaptor.forClass(Iterable.class);
        verify(roles).deleteAll(removed.capture());
        assertThat(removed.getValue()).extracting(ThirdPartyRoleAssignment::getRole)
                .containsExactly(ThirdPartyRole.CUSTOMER);
        ArgumentCaptor<ThirdPartyRoleAssignment> added = ArgumentCaptor.forClass(ThirdPartyRoleAssignment.class);
        verify(roles).save(added.capture());
        assertThat(added.getValue().getRole()).isEqualTo(ThirdPartyRole.SUPPLIER);
    }

    @Test
    @DisplayName("R-99-PN (No aplica) no se puede combinar con otras responsabilidades")
    void notApplicableAlone() {
        ThirdPartyRequest req = new ThirdPartyRequest();
        req.setFiscalResponsibilityIds(List.of(1L, 5L));
        assertThatThrownBy(() -> service.save(COMPANY, tp, req))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("R-99-PN");
        verify(tpResp, never()).save(any());
    }

    @Test
    @DisplayName("Una responsabilidad que no es del país del tercero se rechaza")
    void responsibilityOfOtherCountry() {
        ThirdPartyRequest req = new ThirdPartyRequest();
        req.setFiscalResponsibilityIds(List.of(99L));
        assertThatThrownBy(() -> service.save(COMPANY, tp, req))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("does not exist for country CO");
    }

    @Test
    @DisplayName("Dirección de facturación sin ciudad se rechaza")
    void billingNeedsCity() {
        ThirdPartyRequest req = new ThirdPartyRequest();
        req.setAddresses(List.of(new ThirdPartyAddressDTO(ThirdPartyAddressType.BILLING, "CRA 2", null, null)));
        assertThatThrownBy(() -> service.save(COMPANY, tp, req))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("City is required");
        verify(cities, never()).findById(eq(1L));
    }
}
