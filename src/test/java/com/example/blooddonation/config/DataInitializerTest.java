package com.example.blooddonation.config;

import com.example.blooddonation.entity.Permission;
import com.example.blooddonation.entity.Role;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataInitializerTest {
    @Mock RoleRepository roleRepo;
    @Mock PermissionRepository permissionRepo;
    @InjectMocks DataInitializer initializer;

    @Test void createsMissingCatalogAndRoles() {
        initializer.run(null);
        verify(roleRepo, times(RoleName.values().length)).save(any(Role.class));
        verify(permissionRepo, times(PermissionCode.values().length)).save(any(Permission.class));
    }

    @Test void existingCatalogIsNotOverwritten() {
        when(roleRepo.existsByRoleName(any(RoleName.class))).thenReturn(true);
        when(permissionRepo.findByPermissionCode(anyString())).thenAnswer(i -> {
            PermissionCode code = PermissionCode.valueOf(i.getArgument(0, String.class));
            Permission p = new Permission();
            p.setAllowedRole(code.getAllowedRole());
            return Optional.of(p);
        });
        initializer.run(null);
        verify(roleRepo, never()).save(any(Role.class));
        verify(permissionRepo, never()).save(any(Permission.class));
    }

    @Test void refusesCatalogWithWrongAllowedRole() {
        when(roleRepo.existsByRoleName(any(RoleName.class))).thenReturn(true);
        Permission p = new Permission();
        p.setAllowedRole(AllowedRole.STAFF);
        when(permissionRepo.findByPermissionCode(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS.name()))
                .thenReturn(Optional.of(p));
        assertThrows(IllegalStateException.class, () -> initializer.run(null));
        verify(permissionRepo, never()).save(any(Permission.class));
    }
}