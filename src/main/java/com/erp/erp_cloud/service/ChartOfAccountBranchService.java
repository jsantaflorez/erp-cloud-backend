package com.erp.erp_cloud.service;

import com.erp.erp_cloud.audit.AuditAction;
import com.erp.erp_cloud.audit.AuditEntity;
import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.dto.ChartBranchChangeDTO;
import com.erp.erp_cloud.entity.ChartOfAccounts;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.ChartOfAccountsRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Activacion por paquetes, Fase 1 (2026-12-12; diseno
 * diseno-activacion-cuentas-2026-12-12.md): activate or deactivate a whole
 * branch of the chart in one transaction, with a preview first.
 *
 * ACTIVATE: the account, all its sub-accounts and all its parents (a parent
 * left inactive would hide the branch). No restriction.
 *
 * DEACTIVATE: the account and all its sub-accounts, EXCEPT accounts that
 * must stay usable -- they are skipped and reported, never forced:
 *  - HAS_MOVEMENTS: journal entries (not annulled) or opening balances;
 *  - TAX: parametrized in an active tax;
 *  - DOCUMENT_TYPE: default account of an active document type;
 *  - CLOSING_ACCOUNT: the company's default gain/loss closing account.
 * The parents (inside the branch) of a skipped account stay active too.
 * The single-account deactivate() of ChartOfAccountService is unchanged.
 *
 * The PUC is prefix-hierarchical (validateCodeStructure), so a branch is
 * "every code that starts with the root code".
 */
@Service
public class ChartOfAccountBranchService extends TenantAwareService {

    private final ChartOfAccountsRepository repository;
    private final JdbcTemplate jdbc;

    public ChartOfAccountBranchService(ChartOfAccountsRepository repository, JdbcTemplate jdbc) {
        this.repository = repository;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public ChartBranchChangeDTO preview(Long id, boolean activate) {
        return plan(root(id), activate).toDto();
    }

    @Transactional
    public ChartBranchChangeDTO apply(Long id, boolean activate) {
        ChartOfAccounts root = root(id);
        Plan plan = plan(root, activate);
        List<Long> ids = new ArrayList<>(plan.toChange.keySet());
        for (int from = 0; from < ids.size(); from += 500) {
            List<Long> batch = ids.subList(from, Math.min(from + 500, ids.size()));
            Object[] params = new Object[batch.size() + 2];
            params[0] = activate ? 1 : 0;
            params[1] = currentTenantId();
            for (int i = 0; i < batch.size(); i++) params[i + 2] = batch.get(i);
            jdbc.update("UPDATE chart_of_accounts SET active = ? WHERE company_id = ? AND id IN (%s)"
                    .formatted(String.join(",", batch.stream().map(b -> "?").toList())), params);
        }
        ChartBranchChangeDTO result = plan.toDto();
        audit(AuditEvent.of(activate ? AuditAction.ACTIVATE : AuditAction.DEACTIVATE,
                        AuditEntity.CHART_OF_ACCOUNTS, root.getId(), root.getCode() + " " + root.getName())
                .withSummary((activate ? "Rama activada: " : "Rama desactivada: ") + result.changed() + " cuentas"
                        + (result.skipped().isEmpty() ? "" : "; " + result.skipped().size() + " se dejaron activas"))
                .withAfter(Map.of("cuentas", new ArrayList<>(plan.toChange.values()),
                        "omitidas", result.skipped())));
        return result;
    }

    private ChartOfAccounts root(Long id) {
        return repository.findByIdAndCompany(id, currentTenantId())
                .orElseThrow(() -> new ResourceNotFoundException("ChartOfAccount", id));
    }

    private Plan plan(ChartOfAccounts root, boolean activate) {
        Long companyId = currentTenantId();
        String code = root.getCode();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, code, name, active FROM chart_of_accounts WHERE company_id = ? AND code LIKE ? ORDER BY code",
                companyId, code + "%");
        Plan plan = new Plan(root, activate);
        if (activate) {
            for (Map<String, Object> r : rows) {
                if (!isActive(r)) plan.toChange.put(id(r), (String) r.get("code"));
            }
            // Parents: every account whose code is a proper prefix of the root's.
            for (int len = 1; len < code.length(); len++) {
                jdbc.queryForList("SELECT id, code, active FROM chart_of_accounts WHERE company_id = ? AND code = ?",
                                companyId, code.substring(0, len))
                        .forEach(r -> { if (!isActive(r)) plan.toChange.put(id(r), (String) r.get("code")); });
            }
            return plan;
        }

        Map<Long, String> reasons = protectedAccounts(companyId, code);
        Set<String> keepCodes = new HashSet<>();
        for (Map<String, Object> r : rows) {
            String reason = reasons.get(id(r));
            if (reason != null && isActive(r)) {
                String c = (String) r.get("code");
                plan.skipped.add(new ChartBranchChangeDTO.Skipped(c, (String) r.get("name"), reason));
                for (int len = code.length(); len <= c.length(); len++) keepCodes.add(c.substring(0, len));
            }
        }
        for (Map<String, Object> r : rows) {
            if (isActive(r) && !keepCodes.contains((String) r.get("code"))) {
                plan.toChange.put(id(r), (String) r.get("code"));
            }
        }
        return plan;
    }

    /** Accounts of the branch that must stay active, with the first reason found. */
    private Map<Long, String> protectedAccounts(Long companyId, String code) {
        Map<Long, String> reasons = new LinkedHashMap<>();
        String like = code + "%";
        put(reasons, "HAS_MOVEMENTS", jdbc.queryForList("""
                SELECT DISTINCT i.account_id FROM journal_entry_items i
                JOIN journal_entries e ON e.company_id = i.company_id AND e.id = i.journal_entry_id
                JOIN chart_of_accounts a ON a.company_id = i.company_id AND a.id = i.account_id
                WHERE i.company_id = ? AND a.code LIKE ? AND e.is_annulled = 0
                """, Long.class, companyId, like));
        put(reasons, "HAS_MOVEMENTS", jdbc.queryForList("""
                SELECT DISTINCT b.account_id FROM account_opening_balances b
                JOIN chart_of_accounts a ON a.company_id = b.company_id AND a.id = b.account_id
                WHERE b.company_id = ? AND a.code LIKE ? AND b.balance <> 0
                """, Long.class, companyId, like));
        put(reasons, "TAX", jdbc.queryForList("""
                SELECT t.account_id FROM taxes t
                JOIN chart_of_accounts a ON a.company_id = t.company_id AND a.id = t.account_id
                WHERE t.company_id = ? AND t.active = 1 AND a.code LIKE ?
                """, Long.class, companyId, like));
        put(reasons, "DOCUMENT_TYPE", jdbc.queryForList("""
                SELECT d.default_account_id FROM document_types d
                JOIN chart_of_accounts a ON a.company_id = d.company_id AND a.id = d.default_account_id
                WHERE d.company_id = ? AND d.active = 1 AND a.code LIKE ?
                """, Long.class, companyId, like));
        jdbc.queryForList("SELECT default_gain_account_id, default_loss_account_id FROM t_companies WHERE company_id = ?",
                companyId).forEach(r -> r.values().forEach(v -> {
                    if (v != null) reasons.putIfAbsent(((Number) v).longValue(), "CLOSING_ACCOUNT");
                }));
        return reasons;
    }

    private static void put(Map<Long, String> reasons, String reason, List<Long> ids) {
        ids.forEach(i -> reasons.putIfAbsent(i, reason));
    }

    private static Long id(Map<String, Object> r) {
        return ((Number) r.get("id")).longValue();
    }

    private static boolean isActive(Map<String, Object> r) {
        Object v = r.get("active");
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        if (v instanceof byte[] bytes) return bytes.length > 0 && bytes[0] != 0;
        return false;
    }

    private static final class Plan {
        final ChartOfAccounts root;
        final boolean activate;
        final Map<Long, String> toChange = new LinkedHashMap<>();
        final List<ChartBranchChangeDTO.Skipped> skipped = new ArrayList<>();

        Plan(ChartOfAccounts root, boolean activate) {
            this.root = root;
            this.activate = activate;
        }

        ChartBranchChangeDTO toDto() {
            return new ChartBranchChangeDTO(root.getCode(), root.getName(), activate, toChange.size(), skipped);
        }
    }
}
