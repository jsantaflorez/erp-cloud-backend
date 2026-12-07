package com.erp.erp_cloud.service;

import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.Permission;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.repository.PermissionRepository;
import com.erp.erp_cloud.repository.RoleRepository;
import com.erp.erp_cloud.security.StandardProfile;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Alta de empresas, paso 1 (2026-12-07): creates the standard profiles of a
 * company (StandardProfile) that it does not have yet, with their permission
 * matrix and marked as system roles. Idempotent: a profile the company
 * already has (by code) is left exactly as it is. If the default name is
 * taken by another profile of the company, " (estándar)" is appended, same
 * rule as V24.
 */
@Service
public class StandardProfileSeeder {

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final EntityManager entityManager;

    public StandardProfileSeeder(RoleRepository roles, PermissionRepository permissions, EntityManager entityManager) {
        this.roles = roles;
        this.permissions = permissions;
        this.entityManager = entityManager;
    }

    /** Returns the standard profiles of the company by profile, created or existing. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<StandardProfile, Role> seed(Long companyId) {
        List<Role> existing = roles.findAvailableForCompany(companyId);
        Set<String> takenNames = new HashSet<>();
        existing.forEach(r -> takenNames.add(r.getName().toLowerCase()));

        Map<StandardProfile, Role> out = new EnumMap<>(StandardProfile.class);
        for (StandardProfile profile : StandardProfile.values()) {
            Role role = existing.stream().filter(r -> profile.code().equals(r.getCode())).findFirst().orElse(null);
            if (role == null) {
                String name = profile.defaultName();
                if (takenNames.contains(name.toLowerCase())) {
                    name = name + " (estándar)";
                }
                role = new Role();
                role.setCompany(entityManager.getReference(Company.class, companyId));
                role.setName(name);
                role.setCode(profile.code());
                role.setSystemRole(true);
                role.setPermissions(new HashSet<>(resolve(profile)));
                role = roles.save(role);
                takenNames.add(name.toLowerCase());
            }
            out.put(profile, role);
        }
        return out;
    }

    private List<Permission> resolve(StandardProfile profile) {
        List<Permission> found = permissions.findByCodeIn(profile.permissionCodes());
        if (found.size() != profile.permissionCodes().size()) {
            throw new IllegalStateException("Permission catalog is missing codes of " + profile
                    + "; expected " + profile.permissionCodes());
        }
        return found;
    }
}
