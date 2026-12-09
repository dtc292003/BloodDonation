package com.example.blooddonation.controller;

import com.example.blooddonation.enums.AllowedRole;
import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.service.PermissionService;
import com.example.blooddonation.service.StaffService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PermissionControllerTest {
    private final StaffService staff = mock(StaffService.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final PermissionController controller = new PermissionController(staff, permissions);
    private static final PermissionCode GUARD = PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS;
    private static final PermissionCode CODE = PermissionCode.ADMIN_REVIEW_EVENTS;

    private Jwt jwt() {
        return Jwt.withTokenValue("test-token").header("alg", "HS256").subject("13").build();
    }

    @Test void selfUsesJwtSubject() {
        when(permissions.getGrantedPermissions(13, 13)).thenReturn(List.of());
        assertTrue(controller.myPermissions(jwt()).isEmpty());
        verify(permissions).getGrantedPermissions(13, 13);
    }

    @Test void staffCatalogUsesExistingStaffService() {
        when(staff.getStaffCatalog(13)).thenReturn(List.of());
        assertTrue(controller.staffCatalog(jwt()).isEmpty());
        verify(staff).getStaffCatalog(13);
    }

    @Test void adminCatalogRequiresDelegationPermission() {
        assertThrows(AccessDeniedException.class, () -> controller.adminCatalog(jwt()));
        verify(permissions, never()).getCatalog(any());
    }

    @Test void adminCatalogUsesAdminRole() {
        when(permissions.hasPermission(13, GUARD)).thenReturn(true);
        when(permissions.getCatalog(AllowedRole.ADMIN)).thenReturn(List.of());
        assertTrue(controller.adminCatalog(jwt()).isEmpty());
        verify(permissions).getCatalog(AllowedRole.ADMIN);
    }

    @Test void grantDelegatesToService() {
        when(permissions.hasPermission(13, GUARD)).thenReturn(true);
        assertEquals(HttpStatus.NO_CONTENT, controller.grantAdminPermission(jwt(), 99, CODE).getStatusCode());
        verify(permissions).grantPermission(13, 99, CODE);
    }

    @Test void revokeDelegatesToService() {
        when(permissions.hasPermission(13, GUARD)).thenReturn(true);
        assertEquals(HttpStatus.NO_CONTENT, controller.revokeAdminPermission(jwt(), 99, CODE).getStatusCode());
        verify(permissions).revokePermission(13, 99, CODE);
    }

    @Test void adminCannotUseAdminEndpointForStaffCode() {
        when(permissions.hasPermission(13, GUARD)).thenReturn(true);
        assertThrows(AccessDeniedException.class,
                () -> controller.grantAdminPermission(jwt(), 99, PermissionCode.STAFF_CHECK_IN));
        verify(permissions, never()).grantPermission(anyInt(), anyInt(), any());
    }
}