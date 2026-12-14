package com.erp.erp_cloud.service;

import com.erp.erp_cloud.dto.platform.ChartActivationPackageDTO;
import com.erp.erp_cloud.enums.ChartTemplateType;
import com.erp.erp_cloud.exception.InvalidOperationException;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Activacion de cuentas por paquetes (2026-12-12, Fase 1; diseno
 * diseno-activacion-cuentas-2026-12-12.md, migracion V28).
 *
 * A new company with a PUC template gets every template account, but only
 * the BASE package + its ENTITY type (capital) + the SECTOR and MODULE
 * packages chosen by the platform administrator stay active. Everything
 * else is deactivated (never deleted) and can be activated later.
 *
 * A prefix activates the account with that code, all its sub-accounts and
 * all its parents (an active sub-account under an inactive group would be
 * an orphan in the plan and in the reports).
 *
 * A template without packages (today SOLIDARIO) is left as before: every
 * account active.
 */
@Service
public class ChartActivationService {

    public static final String KIND_BASE = "BASE";
    public static final String KIND_ENTITY = "ENTITY";
    public static final String KIND_SECTOR = "SECTOR";
    public static final String KIND_MODULE = "MODULE";

    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;

    public ChartActivationService(JdbcTemplate jdbc, EntityManager entityManager) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<ChartActivationPackageDTO> listPackages(ChartTemplateType template) {
        return jdbc.query("""
                SELECT code, kind, name, display_order FROM chart_activation_packages
                WHERE template_type = ? ORDER BY FIELD(kind, 'BASE', 'ENTITY', 'SECTOR', 'MODULE'), display_order, code
                """, (rs, i) -> new ChartActivationPackageDTO(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4)),
                template.name());
    }

    /**
     * Validates the choice against the template's packages. Returns false
     * when the template has no packages (nothing to choose, nothing to apply).
     */
    @Transactional(readOnly = true)
    public boolean validateChoice(ChartTemplateType template, String entityType, List<String> sectors, List<String> modules) {
        List<ChartActivationPackageDTO> packages = listPackages(template);
        if (packages.isEmpty()) {
            return false;
        }
        Map<String, String> kindByCode = packages.stream()
                .collect(Collectors.toMap(ChartActivationPackageDTO::code, ChartActivationPackageDTO::kind));
        if (entityType == null || entityType.isBlank() || !KIND_ENTITY.equals(kindByCode.get(entityType))) {
            throw new InvalidOperationException("Choose the company's entity type.", "CHART_ENTITY_TYPE_REQUIRED");
        }
        if (sectors == null || sectors.isEmpty()) {
            throw new InvalidOperationException("Choose at least one economic sector.", "CHART_SECTOR_REQUIRED");
        }
        for (String s : sectors) {
            if (!KIND_SECTOR.equals(kindByCode.get(s))) {
                throw new InvalidOperationException("Unknown sector package: " + s, "CHART_PACKAGE_UNKNOWN");
            }
        }
        for (String m : modules == null ? List.<String>of() : modules) {
            if (!KIND_MODULE.equals(kindByCode.get(m))) {
                throw new InvalidOperationException("Unknown module package: " + m, "CHART_PACKAGE_UNKNOWN");
            }
        }
        return true;
    }

    /**
     * Leaves active only the accounts covered by BASE + the chosen packages
     * (with sub-accounts and parents). Must run in the provisioning
     * transaction, after the template import. Returns the number of active
     * accounts.
     */
    @Transactional
    public int apply(Long companyId, ChartTemplateType template, String entityType, List<String> sectors, List<String> modules) {
        List<String> chosen = new ArrayList<>();
        chosen.add(entityType);
        chosen.addAll(sectors);
        if (modules != null) chosen.addAll(modules);

        List<String> prefixes = jdbc.queryForList("""
                SELECT DISTINCT x.prefix FROM chart_activation_package_prefixes x
                JOIN chart_activation_packages p ON p.id = x.package_id
                WHERE p.template_type = ? AND (p.kind = 'BASE' OR p.code IN (%s))
                """.formatted(String.join(",", chosen.stream().map(c -> "?").toList())),
                String.class, params(template.name(), chosen));

        // The template accounts were saved through JPA in this transaction.
        entityManager.flush();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, code FROM chart_of_accounts WHERE company_id = ?", companyId);
        Map<String, Long> idByCode = rows.stream().collect(Collectors.toMap(
                r -> (String) r.get("code"), r -> ((Number) r.get("id")).longValue()));

        Set<String> active = activeCodes(idByCode.keySet(), prefixes);
        jdbc.update("UPDATE chart_of_accounts SET active = 0 WHERE company_id = ?", companyId);
        List<Long> ids = active.stream().map(idByCode::get).toList();
        for (int from = 0; from < ids.size(); from += 500) {
            List<Long> batch = ids.subList(from, Math.min(from + 500, ids.size()));
            jdbc.update("UPDATE chart_of_accounts SET active = 1 WHERE company_id = ? AND id IN (%s)"
                            .formatted(String.join(",", batch.stream().map(b -> "?").toList())),
                    params(companyId, batch));
        }
        return active.size();
    }

    /** Codes covered by the prefixes: the code itself, its sub-accounts and its parents. */
    static Set<String> activeCodes(Set<String> allCodes, List<String> prefixes) {
        Set<String> matched = new LinkedHashSet<>();
        for (String code : allCodes) {
            for (String p : prefixes) {
                if (code.startsWith(p)) {
                    matched.add(code);
                    break;
                }
            }
        }
        Set<String> result = new HashSet<>(matched);
        for (String code : matched) {
            for (int len = 1; len < code.length(); len++) {
                String parent = code.substring(0, len);
                if (allCodes.contains(parent)) {
                    result.add(parent);
                }
            }
        }
        return result;
    }

    private static Object[] params(Object first, List<?> rest) {
        Object[] p = new Object[rest.size() + 1];
        p[0] = first;
        for (int i = 0; i < rest.size(); i++) p[i + 1] = rest.get(i);
        return p;
    }
}
