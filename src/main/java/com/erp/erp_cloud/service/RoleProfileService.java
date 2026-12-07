package com.erp.erp_cloud.service;

import com.erp.erp_cloud.audit.AuditAction;
import com.erp.erp_cloud.audit.AuditEntity;
import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.dto.PermissionOptionDTO;
import com.erp.erp_cloud.dto.RoleProfileDTO;
import com.erp.erp_cloud.dto.RoleProfileRequest;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.Permission;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.PermissionRepository;
import com.erp.erp_cloud.repository.RoleRepository;
import com.erp.erp_cloud.repository.UserRoleRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Perfiles restringidos, paso 2 (2026-12-07): profile editor per company.
 * Decided with the user:
 *  - standard profiles (systemRole: Administrador, Auxiliar / Contador,
 *    Digitador, Consulta, and SYS_ADMIN) are locked; they can only be
 *    duplicated into a custom profile;
 *  - managed under the existing "Administrar usuarios" permission;
 *  - a custom profile can be deleted only when no user holds it.
 * Permissions travel in the session token: a change applies to a user the
 * next time they sign in or switch company.
 */
@Service
@Transactional
public class RoleProfileService extends TenantAwareService {

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final UserRoleRepository userRoles;
    private final EntityManager entityManager;

    public RoleProfileService(RoleRepository roles, PermissionRepository permissions,
                              UserRoleRepository userRoles, EntityManager entityManager) {
        this.roles = roles;
        this.permissions = permissions;
        this.userRoles = userRoles;
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public List<RoleProfileDTO> list() {
        Long companyId = currentTenantId();
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] r : userRoles.countUsersByRole(companyId)) {
            counts.put((Long) r[0], ((Number) r[1]).longValue());
        }
        return roles.findAvailableForCompany(companyId).stream()
                .map(r -> toDto(r, counts.getOrDefault(r.getId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PermissionOptionDTO> catalog() {
        return permissions.findAllByOrderByModuleAscCodeAsc().stream()
                .map(p -> new PermissionOptionDTO(p.getCode(), p.getResource(), p.getAction(), p.getModule()))
                .toList();
    }

    public RoleProfileDTO create(RoleProfileRequest request) {
        Long companyId = currentTenantId();
        String name = cleanName(request.getName());
        requireNameFree(companyId, name, null);

        Set<Permission> perms;
        if (request.getPermissionCodes() != null) {
            perms = resolve(request.getPermissionCodes());
        } else if (request.getCopyFromRoleId() != null) {
            perms = new HashSet<>(ownRole(request.getCopyFromRoleId()).getPermissions());
        } else {
            perms = new HashSet<>();
        }

        Role role = new Role();
        role.setCompany(entityManager.getReference(Company.class, companyId));
        role.setName(name);
        role.setCode(newCustomCode(companyId));
        role.setSystemRole(false);
        role.setPermissions(perms);
        Role saved = roles.save(role);

        RoleProfileDTO dto = toDto(saved, 0);
        audit(AuditEvent.of(AuditAction.CREATE, AuditEntity.ROLE, saved.getId(), saved.getName())
                .withSummary(request.getCopyFromRoleId() != null ? "Duplicado de otro perfil" : null)
                .withAfter(dto));
        return dto;
    }

    public RoleProfileDTO update(Long id, RoleProfileRequest request) {
        Long companyId = currentTenantId();
        Role role = ownRole(id);
        requireCustom(role);
        RoleProfileDTO before = toDto(role, 0);

        String name = cleanName(request.getName());
        requireNameFree(companyId, name, role.getId());
        role.setName(name);
        if (request.getPermissionCodes() != null) {
            role.setPermissions(resolve(request.getPermissionCodes()));
        }
        Role saved = roles.save(role);

        RoleProfileDTO after = toDto(saved, 0);
        audit(AuditEvent.of(AuditAction.UPDATE, AuditEntity.ROLE, saved.getId(), saved.getName())
                .withBefore(before).withAfter(after));
        return after;
    }

    public void delete(Long id) {
        Long companyId = currentTenantId();
        Role role = ownRole(id);
        requireCustom(role);
        boolean inUse = userRoles.countUsersByRole(companyId).stream()
                .anyMatch(r -> role.getId().equals(r[0]) && ((Number) r[1]).longValue() > 0);
        if (inUse) {
            throw new InvalidOperationException(
                    "The profile is assigned to users; remove it from them first.", "ROLE_IN_USE");
        }
        RoleProfileDTO before = toDto(role, 0);
        roles.delete(role);
        audit(AuditEvent.of(AuditAction.DELETE, AuditEntity.ROLE, id, before.name()).withBefore(before));
    }

    // ── helpers ───────────────────────────────────────────────────────

    private Role ownRole(Long id) {
        Long companyId = currentTenantId();
        return roles.findById(id)
                .filter(r -> r.getCompany() != null && companyId.equals(r.getCompany().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Profile not found under this company"));
    }

    private static void requireCustom(Role role) {
        if (role.isSystemRole()) {
            throw new InvalidOperationException(
                    "Standard profiles cannot be changed; duplicate it to make your own.", "ROLE_SYSTEM_LOCKED");
        }
    }

    private void requireNameFree(Long companyId, String name, Long exceptId) {
        boolean taken = roles.findAvailableForCompany(companyId).stream()
                .anyMatch(r -> r.getName().equalsIgnoreCase(name) && !r.getId().equals(exceptId));
        if (taken) {
            throw new InvalidOperationException("Another profile already has that name.", "ROLE_NAME_TAKEN");
        }
    }

    private static String cleanName(String name) {
        String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) {
            throw new InvalidOperationException("The profile name is required.", "ROLE_NAME_REQUIRED");
        }
        return n;
    }

    private Set<Permission> resolve(Collection<String> codes) {
        Set<String> wanted = new LinkedHashSet<>(codes);
        wanted.remove(null);
        List<Permission> found = permissions.findByCodeIn(wanted);
        if (found.size() != wanted.size()) {
            Set<String> known = new HashSet<>();
            found.forEach(p -> known.add(p.getCode()));
            wanted.removeAll(known);
            throw new InvalidOperationException("Unknown permissions: " + wanted, "INVALID_PERMISSION");
        }
        return new HashSet<>(found);
    }

    private String newCustomCode(Long companyId) {
        String code;
        do {
            code = "CUSTOM_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        } while (roles.existsByCodeAndCompanyId(code, companyId));
        return code;
    }

    private static RoleProfileDTO toDto(Role r, long userCount) {
        return new RoleProfileDTO(r.getId(), r.getName(), r.getCode(), r.isSystemRole(), userCount,
                r.getPermissions().stream().map(Permission::getCode).sorted().toList());
    }
}
