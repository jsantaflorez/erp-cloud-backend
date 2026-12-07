package com.erp.erp_cloud.service;

import com.erp.erp_cloud.dto.RoleProfileRequest;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.Permission;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.PermissionRepository;
import com.erp.erp_cloud.repository.RoleRepository;
import com.erp.erp_cloud.repository.UserRoleRepository;
import com.erp.erp_cloud.security.context.TenantContext;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Perfiles paso 2: standard profiles locked, profiles in use not deletable, unknown permissions rejected. */
class RoleProfileServiceTest {

    private static final Long COMPANY_ID = 4L;

    private RoleRepository roles;
    private PermissionRepository permissions;
    private UserRoleRepository userRoles;
    private RoleProfileService service;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant(COMPANY_ID);
        roles = mock(RoleRepository.class);
        permissions = mock(PermissionRepository.class);
        userRoles = mock(UserRoleRepository.class);
        service = new RoleProfileService(roles, permissions, userRoles, mock(EntityManager.class));
        when(roles.save(any(Role.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static Role role(Long id, String name, boolean system) {
        Company c = new Company();
        c.setId(COMPANY_ID);
        Role r = new Role();
        r.setId(id);
        r.setCompany(c);
        r.setName(name);
        r.setCode(system ? "DIGITADOR" : "CUSTOM_1");
        r.setSystemRole(system);
        return r;
    }

    private static RoleProfileRequest request(String name, List<String> codes) {
        RoleProfileRequest req = new RoleProfileRequest();
        req.setName(name);
        req.setPermissionCodes(codes);
        return req;
    }

    @Test
    @DisplayName("Un perfil estándar no se puede editar")
    void standardProfileIsLocked() {
        when(roles.findById(1L)).thenReturn(Optional.of(role(1L, "Digitador", true)));
        assertThatThrownBy(() -> service.update(1L, request("Digitador 2", List.of())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("Standard profiles");
        verify(roles, never()).save(any());
    }

    @Test
    @DisplayName("Un perfil asignado a usuarios no se puede borrar")
    void profileInUseCannotBeDeleted() {
        when(roles.findById(9L)).thenReturn(Optional.of(role(9L, "Caja", false)));
        when(userRoles.countUsersByRole(COMPANY_ID)).thenReturn(List.<Object[]>of(new Object[]{9L, 2L}));
        assertThatThrownBy(() -> service.delete(9L))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("assigned to users");
        verify(roles, never()).delete(any());
    }

    @Test
    @DisplayName("Un permiso que no existe se rechaza")
    void unknownPermissionRejected() {
        when(roles.findAvailableForCompany(COMPANY_ID)).thenReturn(List.of());
        when(permissions.findByCodeIn(any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.create(request("Caja", List.of("NOPE"))))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("NOPE");
    }

    @Test
    @DisplayName("Duplicar copia los permisos del perfil de origen y crea un perfil propio")
    void duplicateCopiesPermissions() {
        Role source = role(1L, "Digitador", true);
        Permission p = new Permission();
        p.setCode("JOURNAL_ENTRY_CREATE");
        source.getPermissions().add(p);
        when(roles.findById(1L)).thenReturn(Optional.of(source));
        when(roles.findAvailableForCompany(COMPANY_ID)).thenReturn(List.of(source));

        RoleProfileRequest req = request("Digitador caja", null);
        req.setCopyFromRoleId(1L);
        var created = service.create(req);

        assertThat(created.systemRole()).isFalse();
        assertThat(created.code()).startsWith("CUSTOM_");
        assertThat(created.permissionCodes()).containsExactly("JOURNAL_ENTRY_CREATE");
    }
}
