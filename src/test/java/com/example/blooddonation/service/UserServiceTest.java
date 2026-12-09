package com.example.blooddonation.service;

import com.example.blooddonation.entity.Role;
import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.entity.Permission;
import com.example.blooddonation.repository.PermissionRepository;
import com.example.blooddonation.repository.UserPermissionRepository;
import org.springframework.security.access.AccessDeniedException;
import java.util.List;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.RefreshTokenRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.service.impl.UserServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.Instant;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {
    @Mock UserRepository userRepo;
    @Mock RefreshTokenRepository refreshTokenRepo;
    @Mock PermissionRepository permissionRepo;
    @Mock UserPermissionRepository userPermissionRepo;
    @InjectMocks UserServiceImpl service;

    private User account(int id, RoleName roleName, UserStatus status) {
        Role role = new Role();
        role.setRoleName(roleName);
        User user = new User();
        user.setUserId(id);
        user.setRole(role);
        user.setUserStatus(status);
        user.setEmailVerified(true);
        user.setPasswordHash("test-only-hash");
        if (roleName == RoleName.ADMIN || roleName == RoleName.STAFF) {
            Employee employee = new Employee();
            employee.setUser(user);
            employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
            user.setEmployee(employee);
        }
        return user;
    }

    private static final PermissionCode MANAGE = PermissionCode.ADMIN_MANAGE_USERS;
    private static final PermissionCode GUARD = PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS;

    private void guard() {
        when(permissionRepo.findByCodeForUpdate(GUARD.name())).thenReturn(Optional.of(new Permission()));
    }

    private void allow(PermissionCode code) {
        when(userPermissionRepo.existsByUser_UserIdAndPermission_PermissionCodeAndPermission_AllowedRole(
                1, code.name(), AllowedRole.ADMIN)).thenReturn(true);
    }

    private void admin() {
        guard();
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(account(1, RoleName.ADMIN, UserStatus.ACTIVE)));
        allow(MANAGE);
    }

    private void fullAdmins(List<Integer> ids) {
        var codes = PermissionCode.adminCodes();
        when(userPermissionRepo.findFullyPrivilegedAdminIds(RoleName.ADMIN, UserStatus.ACTIVE,
                EmploymentStatus.ACTIVE, AllowedRole.ADMIN, codes, (long) codes.size())).thenReturn(ids);
    }

    private User target(RoleName role, UserStatus status) {
        User user = account(2, role, status);
        when(userRepo.findByIdForUpdate(2)).thenReturn(Optional.of(user));
        return user;
    }

    private void noChanges() {
        verify(userRepo, never()).save(any(User.class));
        verifyNoInteractions(refreshTokenRepo);
    }

    @Test void locksActiveUserAndRevokesTokens() {
        admin();
        User user = target(RoleName.USER, UserStatus.ACTIVE);
        when(userRepo.save(user)).thenReturn(user);
        assertEquals(UserStatus.LOCKED, service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test").getUserStatus());
        assertEquals(1, user.getTokenVersion());
        verify(refreshTokenRepo).revokeAllByUserId(eq(2), any(Instant.class));
    }

    @Test void unlocksVerifiedUserAndRevokesTokens() {
        admin();
        User user = target(RoleName.USER, UserStatus.LOCKED);
        when(userRepo.save(user)).thenReturn(user);
        assertEquals(UserStatus.ACTIVE, service.changeStatusByAdmin(2, 1, ActionType.UNLOCK, "test").getUserStatus());
        assertEquals(1, user.getTokenVersion());
        verify(refreshTokenRepo).revokeAllByUserId(eq(2), any(Instant.class));
    }

    @Test void rejectsAlreadyLockedUser() {
        admin();
        User user = target(RoleName.USER, UserStatus.LOCKED);
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test"));
        assertEquals(UserStatus.LOCKED, user.getUserStatus());
        noChanges();
    }

    @Test void rejectsUnverifiedAccountUnlock() {
        admin();
        User user = target(RoleName.USER, UserStatus.LOCKED);
        user.setEmailVerified(false);
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.UNLOCK, "test"));
        assertEquals(UserStatus.LOCKED, user.getUserStatus());
        noChanges();
    }

    @Test void rejectsUnlockBeforeTemporaryPasswordChange() {
        admin();
        User user = target(RoleName.STAFF, UserStatus.LOCKED);
        user.setMustChangePassword(true);
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.UNLOCK, "test"));
        noChanges();
    }

    @Test void rejectsNonAdmin() {
        guard();
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(account(1, RoleName.USER, UserStatus.ACTIVE)));
        target(RoleName.USER, UserStatus.ACTIVE);
        assertThrows(AccessDeniedException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test"));
        noChanges();
    }

    @Test void rejectsLockedAdmin() {
        guard();
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(account(1, RoleName.ADMIN, UserStatus.LOCKED)));
        target(RoleName.USER, UserStatus.ACTIVE);
        assertThrows(AccessDeniedException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test"));
        noChanges();
    }

    @Test void rejectsAdminWithoutUserManagementPermission() {
        guard();
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(account(1, RoleName.ADMIN, UserStatus.ACTIVE)));
        target(RoleName.USER, UserStatus.ACTIVE);
        assertThrows(AccessDeniedException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test"));
        noChanges();
    }

    @Test void rejectsAdminTargetWithoutDelegationPermission() {
        admin();
        target(RoleName.ADMIN, UserStatus.ACTIVE);
        assertThrows(AccessDeniedException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test"));
        noChanges();
    }

    @Test void rejectsSelfLock() {
        assertThrows(AccessDeniedException.class, () -> service.changeStatusByAdmin(1, 1, ActionType.LOCK, "test"));
        verifyNoInteractions(userRepo, permissionRepo, userPermissionRepo, refreshTokenRepo);
    }

    @Test void protectsLastFullyPrivilegedAdmin() {
        admin(); allow(GUARD);
        User user = target(RoleName.ADMIN, UserStatus.ACTIVE);
        fullAdmins(List.of(2));
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test"));
        assertEquals(UserStatus.ACTIVE, user.getUserStatus());
        assertEquals(0, user.getTokenVersion());
        noChanges();
    }

    @Test void locksAdminWhenAnotherFullAdminRemains() {
        admin(); allow(GUARD);
        User user = target(RoleName.ADMIN, UserStatus.ACTIVE);
        fullAdmins(List.of(1, 2));
        when(userRepo.save(user)).thenReturn(user);
        assertEquals(UserStatus.LOCKED, service.changeStatusByAdmin(2, 1, ActionType.LOCK, "test").getUserStatus());
        assertEquals(1, user.getTokenVersion());
        var order = inOrder(permissionRepo, userRepo, refreshTokenRepo);
        order.verify(permissionRepo).findByCodeForUpdate(GUARD.name());
        order.verify(userRepo).findByIdForUpdate(1);
        order.verify(userRepo).findByIdForUpdate(2);
        order.verify(userRepo).save(user);
        order.verify(refreshTokenRepo).revokeAllByUserId(eq(2), any(Instant.class));
    }

    @Test void unlocksEligibleAdmin() {
        admin(); allow(GUARD);
        User user = target(RoleName.ADMIN, UserStatus.LOCKED);
        when(userRepo.save(user)).thenReturn(user);
        assertEquals(UserStatus.ACTIVE, service.changeStatusByAdmin(2, 1, ActionType.UNLOCK, "test").getUserStatus());
        verify(refreshTokenRepo).revokeAllByUserId(eq(2), any(Instant.class));
    }

    @Test void refusesUnlockFormerStaff() {
        admin();
        User user = target(RoleName.STAFF, UserStatus.LOCKED);
        user.getEmployee().setEmploymentStatus(EmploymentStatus.LEFT);
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.UNLOCK, "test"));
        noChanges();
    }

    @Test void rejectsBlankReason() {
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.LOCK, " "));
        verifyNoInteractions(userRepo, refreshTokenRepo);
    }

    @Test void medicalApprovalIsNotAUserStatusAction() {
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.APPROVE, "test"));
        assertThrows(IllegalArgumentException.class, () -> service.changeStatusByAdmin(2, 1, ActionType.REJECT, "test"));
        verifyNoInteractions(userRepo, refreshTokenRepo);
    }
}