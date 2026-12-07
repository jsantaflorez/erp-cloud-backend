package com.erp.erp_cloud.service;

import com.erp.erp_cloud.dto.FiscalResponsibilityDTO;
import com.erp.erp_cloud.dto.ThirdPartyAddressDTO;
import com.erp.erp_cloud.dto.ThirdPartyRequest;
import com.erp.erp_cloud.dto.ThirdPartyResponseDTO;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.FiscalResponsibility;
import com.erp.erp_cloud.entity.ThirdParty;
import com.erp.erp_cloud.entity.ThirdPartyAddress;
import com.erp.erp_cloud.entity.ThirdPartyFiscalResponsibility;
import com.erp.erp_cloud.entity.ThirdPartyRoleAssignment;
import com.erp.erp_cloud.enums.ThirdPartyAddressType;
import com.erp.erp_cloud.enums.ThirdPartyRole;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.CityRepository;
import com.erp.erp_cloud.repository.FiscalResponsibilityRepository;
import com.erp.erp_cloud.repository.ThirdPartyAddressRepository;
import com.erp.erp_cloud.repository.ThirdPartyFiscalResponsibilityRepository;
import com.erp.erp_cloud.repository.ThirdPartyRoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * C7 (2026-12-07, audit F2-10): roles, RUT responsibilities and addresses of a
 * third party (child tables of V23). ThirdPartyService calls it after saving
 * the third party itself.
 *
 * Rules (decided with the user):
 *  - roles: the 5 fixed ones, several per third party;
 *  - responsibilities: closed catalog PER COUNTRY -- only the ones of the
 *    country of the third party's city; "R-99-PN No aplica" goes alone;
 *  - addresses: MAIN is always third_parties.address + city_id (what
 *    certificates and reports read); BILLING and SHIPPING are optional.
 * A null list in the request leaves that part as it is.
 */
@Service
@Transactional
public class ThirdPartyChildrenService {

    static final String DEFAULT_COUNTRY = "CO";
    static final String NOT_APPLICABLE_CODE = "R-99-PN";

    private final ThirdPartyRoleRepository roles;
    private final ThirdPartyFiscalResponsibilityRepository tpResponsibilities;
    private final FiscalResponsibilityRepository catalog;
    private final ThirdPartyAddressRepository addresses;
    private final CityRepository cities;

    public ThirdPartyChildrenService(ThirdPartyRoleRepository roles,
                                     ThirdPartyFiscalResponsibilityRepository tpResponsibilities,
                                     FiscalResponsibilityRepository catalog,
                                     ThirdPartyAddressRepository addresses,
                                     CityRepository cities) {
        this.roles = roles;
        this.tpResponsibilities = tpResponsibilities;
        this.catalog = catalog;
        this.addresses = addresses;
        this.cities = cities;
    }

    // ── write ─────────────────────────────────────────────────────────

    public void save(Long companyId, ThirdParty tp, ThirdPartyRequest request) {
        syncMainAddress(companyId, tp);
        if (request == null) {
            return;
        }
        if (request.getRoles() != null) {
            saveRoles(companyId, tp.getId(), request.getRoles());
        }
        if (request.getFiscalResponsibilityIds() != null) {
            saveResponsibilities(companyId, tp, request.getFiscalResponsibilityIds());
        }
        if (request.getAddresses() != null) {
            saveOtherAddresses(companyId, tp.getId(), request.getAddresses());
        }
    }

    /** MAIN address = the third party's own address and city. */
    public void syncMainAddress(Long companyId, ThirdParty tp) {
        ThirdPartyAddress main = addresses
                .findByCompanyIdAndThirdPartyIdAndAddressType(companyId, tp.getId(), ThirdPartyAddressType.MAIN)
                .orElseGet(() -> newAddress(companyId, tp.getId(), ThirdPartyAddressType.MAIN));
        main.setAddress(blankToNull(tp.getAddress()));
        main.setCity(tp.getCity());
        addresses.save(main);
    }

    private void saveRoles(Long companyId, Long tpId, List<ThirdPartyRole> wanted) {
        Set<ThirdPartyRole> target = new LinkedHashSet<>(wanted);
        target.remove(null);
        List<ThirdPartyRoleAssignment> current = roles.findByCompanyIdAndThirdPartyId(companyId, tpId);
        List<ThirdPartyRoleAssignment> remove = current.stream().filter(r -> !target.contains(r.getRole())).toList();
        roles.deleteAll(remove);
        Set<ThirdPartyRole> have = current.stream().map(ThirdPartyRoleAssignment::getRole).collect(Collectors.toSet());
        target.stream().filter(r -> !have.contains(r))
                .forEach(r -> roles.save(new ThirdPartyRoleAssignment(companyId, tpId, r)));
    }

    private void saveResponsibilities(Long companyId, ThirdParty tp, List<Long> wantedIds) {
        Set<Long> target = new LinkedHashSet<>(wantedIds);
        target.remove(null);
        String country = countryOf(tp.getCity());
        Map<Long, FiscalResponsibility> valid = catalog.findByCountryIso2AndActiveTrueOrderByCode(country).stream()
                .collect(Collectors.toMap(FiscalResponsibility::getId, f -> f));
        for (Long id : target) {
            if (!valid.containsKey(id)) {
                throw new InvalidOperationException(
                        "Fiscal responsibility " + id + " does not exist for country " + country + ".",
                        "INVALID_FISCAL_RESPONSIBILITY");
            }
        }
        boolean notApplicable = target.stream().anyMatch(id -> NOT_APPLICABLE_CODE.equals(valid.get(id).getCode()));
        if (notApplicable && target.size() > 1) {
            throw new InvalidOperationException(
                    "R-99-PN (No aplica) cannot be combined with other responsibilities.",
                    "FISCAL_RESPONSIBILITY_NOT_APPLICABLE_ALONE");
        }
        Long tpId = tp.getId();
        List<ThirdPartyFiscalResponsibility> current = tpResponsibilities.findByCompanyIdAndThirdPartyId(companyId, tpId);
        tpResponsibilities.deleteAll(current.stream().filter(r -> !target.contains(r.getResponsibilityId())).toList());
        Set<Long> have = current.stream().map(ThirdPartyFiscalResponsibility::getResponsibilityId).collect(Collectors.toSet());
        target.stream().filter(id -> !have.contains(id))
                .forEach(id -> tpResponsibilities.save(new ThirdPartyFiscalResponsibility(companyId, tpId, id)));
    }

    private void saveOtherAddresses(Long companyId, Long tpId, List<ThirdPartyAddressDTO> wanted) {
        Map<ThirdPartyAddressType, ThirdPartyAddressDTO> target = new EnumMap<>(ThirdPartyAddressType.class);
        for (ThirdPartyAddressDTO a : wanted) {
            if (a == null || a.getType() == null || a.getType() == ThirdPartyAddressType.MAIN) {
                continue;
            }
            if (a.getCityId() == null) {
                throw new InvalidOperationException(
                        "City is required for the " + a.getType() + " address.", "ADDRESS_CITY_REQUIRED");
            }
            target.put(a.getType(), a);
        }
        for (ThirdPartyAddressType type : List.of(ThirdPartyAddressType.BILLING, ThirdPartyAddressType.SHIPPING)) {
            var existing = addresses.findByCompanyIdAndThirdPartyIdAndAddressType(companyId, tpId, type);
            ThirdPartyAddressDTO dto = target.get(type);
            if (dto == null) {
                existing.ifPresent(addresses::delete);
                continue;
            }
            City city = cities.findById(dto.getCityId())
                    .orElseThrow(() -> new ResourceNotFoundException("City with ID " + dto.getCityId() + " not found"));
            ThirdPartyAddress row = existing.orElseGet(() -> newAddress(companyId, tpId, type));
            row.setAddress(blankToNull(dto.getAddress() == null ? null : dto.getAddress().trim().toUpperCase()));
            row.setCity(city);
            addresses.save(row);
        }
    }

    // ── read ──────────────────────────────────────────────────────────

    /** Roles, responsibilities and addresses of one third party. */
    @Transactional(readOnly = true)
    public void fill(Long companyId, ThirdPartyResponseDTO dto) {
        if (dto == null || dto.getId() == null) {
            return;
        }
        dto.setRoles(roles.findByCompanyIdAndThirdPartyId(companyId, dto.getId()).stream()
                .map(ThirdPartyRoleAssignment::getRole).sorted().toList());
        Map<Long, FiscalResponsibility> byId = new HashMap<>();
        catalog.findAll().forEach(f -> byId.put(f.getId(), f));
        dto.setFiscalResponsibilities(tpResponsibilities.findByCompanyIdAndThirdPartyId(companyId, dto.getId()).stream()
                .map(r -> byId.get(r.getResponsibilityId()))
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparing(FiscalResponsibility::getCode))
                .map(f -> new FiscalResponsibilityDTO(f.getId(), f.getCode(), f.getName()))
                .toList());
        dto.setAddresses(addresses.findByCompanyIdAndThirdPartyIdOrderByAddressType(companyId, dto.getId()).stream()
                .sorted(Comparator.comparing(ThirdPartyAddress::getAddressType))
                .map(a -> new ThirdPartyAddressDTO(a.getAddressType(), a.getAddress(),
                        a.getCity().getId(), a.getCity().getName()))
                .toList());
    }

    /** Only the roles, for a page of the list (one query). */
    @Transactional(readOnly = true)
    public void fillRoles(Long companyId, Collection<ThirdPartyResponseDTO> dtos) {
        List<Long> ids = dtos.stream().map(ThirdPartyResponseDTO::getId).filter(java.util.Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, List<ThirdPartyRole>> byTp = new HashMap<>();
        roles.findByCompanyIdAndThirdPartyIdIn(companyId, ids)
                .forEach(r -> byTp.computeIfAbsent(r.getThirdPartyId(), k -> new ArrayList<>()).add(r.getRole()));
        dtos.forEach(d -> d.setRoles(byTp.getOrDefault(d.getId(), List.of()).stream().sorted().toList()));
    }

    /** Catalog for the country of the given city (Colombia when no city). */
    @Transactional(readOnly = true)
    public List<FiscalResponsibilityDTO> catalogFor(Long cityId) {
        String country = cityId == null ? DEFAULT_COUNTRY
                : countryOf(cities.findById(cityId).orElse(null));
        return catalog.findByCountryIso2AndActiveTrueOrderByCode(country).stream()
                .map(f -> new FiscalResponsibilityDTO(f.getId(), f.getCode(), f.getName()))
                .toList();
    }

    // ── helpers ───────────────────────────────────────────────────────

    private static String countryOf(City city) {
        if (city == null || city.getCountry() == null || city.getCountry().getIso2() == null) {
            return DEFAULT_COUNTRY;
        }
        return city.getCountry().getIso2().toUpperCase();
    }

    private static ThirdPartyAddress newAddress(Long companyId, Long tpId, ThirdPartyAddressType type) {
        ThirdPartyAddress a = new ThirdPartyAddress();
        a.setCompanyId(companyId);
        a.setThirdPartyId(tpId);
        a.setAddressType(type);
        return a;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
