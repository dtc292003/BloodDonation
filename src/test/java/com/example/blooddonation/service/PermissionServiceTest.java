package com.example.blooddonation.service;

import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.PermissionServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PermissionServiceTest {
    @Mock PermissionRepository permissionRepo;
    @Mock UserPermissionRepository userPermissionRepo;
    @Mock UserRepository userRepo;
    @Mock RefreshTokenRepository refreshTokenRepo;
    @InjectMocks PermissionServiceImpl service;

    private static final PermissionCode STAFF_CODE = PermissionCode.STAFF_CHECK_IN;
    private static final PermissionCode ADMIN_CODE = PermissionCode.ADMIN_REVIEW_EVENTS;
    private static final PermissionCode GUARD = PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS;

    private MedicalUnit unit(int id) {
        MedicalUnit unit = new MedicalUnit();
        unit.setMedicalUnitId(id);
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        return unit;
    }
    private User user(int id, RoleName name, MedicalUnit unit) {
        User u = new User();
        u.setUserId(id);
        Role role = new Role(); role.setRoleName(name); u.setRole(role);
        u.setUserStatus(UserStatus.ACTIVE);
        u.setEmailVerified(true);
        if (name == RoleName.MEDICAL) u.setMedicalUnit(unit);
        if (name == RoleName.STAFF || name == RoleName.ADMIN) {
            Employee employee = new Employee();
            employee.setUser(u); employee.setMedicalUnit(unit);
            employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
            u.setEmployee(employee);
        }
        return u;
    }
    private Permission permission(PermissionCode code) {
        Permission p = new Permission();
        p.setPermissionId(7);
        p.setPermissionCode(code.name());
        p.setAllowedRole(code.getAllowedRole());
        return p;
    }
    private void lockUsers(User actor, User target) {
        when(permissionRepo.findByCodeForUpdate(GUARD.name())).thenReturn(Optional.of(permission(GUARD)));
        when(userRepo.findByIdForUpdate(actor.getUserId())).thenReturn(Optional.of(actor));
        when(userRepo.findByIdForUpdate(target.getUserId())).thenReturn(Optional.of(target));
    }
    private void catalog(PermissionCode code) {
        when(permissionRepo.findByPermissionCode(code.name())).thenReturn(Optional.of(permission(code)));
    }
    private void allow(User actor, PermissionCode code) {
        when(userPermissionRepo.existsByUser_UserIdAndPermission_PermissionCodeAndPermission_AllowedRole(
                actor.getUserId(), code.name(), code.getAllowedRole())).thenReturn(true);
    }
    private void fullAdmins(List<Integer> ids) {
        var codes = PermissionCode.adminCodes();
        when(userPermissionRepo.findFullyPrivilegedAdminIds(RoleName.ADMIN, UserStatus.ACTIVE,
                EmploymentStatus.ACTIVE, AllowedRole.ADMIN, codes, (long) codes.size())).thenReturn(ids);
    }

    @Test void medicalGrantsStaffOfOwnUnitEvenBeforeFirstLogin() {
        var m = unit(1); var actor = user(10, RoleName.MEDICAL, m); var target = user(20, RoleName.STAFF, m);
        target.setUserStatus(UserStatus.PENDING_EMAIL); target.setEmailVerified(false); target.setMustChangePassword(true);
        lockUsers(actor, target); catalog(STAFF_CODE);
        service.grantPermission(10, 20, STAFF_CODE);
        verify(userPermissionRepo).saveAndFlush(any(UserPermission.class));
        assertEquals(1, target.getTokenVersion());
        assertTrue(target.isMustChangePassword());
        verify(refreshTokenRepo).revokeAllByUserId(eq(20), any(Instant.class));
    }
    @Test void medicalCannotGrantOutsideUnit() {
        lockUsers(user(10, RoleName.MEDICAL, unit(1)), user(20, RoleName.STAFF, unit(2)));
        assertThrows(AccessDeniedException.class, () -> service.grantPermission(10, 20, STAFF_CODE));
        verifyNoInteractions(userPermissionRepo, refreshTokenRepo);
    }
    @Test void medicalCannotGrantAdminPermissionToStaff() {
        var m = unit(1); lockUsers(user(10, RoleName.MEDICAL, m), user(20, RoleName.STAFF, m));
        assertThrows(AccessDeniedException.class, () -> service.grantPermission(10, 20, ADMIN_CODE));
        verifyNoInteractions(userPermissionRepo, refreshTokenRepo);
    }
    @Test void medicalCannotManageAdmin() {
        lockUsers(user(10, RoleName.MEDICAL, unit(1)), user(20, RoleName.ADMIN, null));
        assertThrows(AccessDeniedException.class, () -> service.grantPermission(10, 20, ADMIN_CODE));
    }
    @Test void duplicateGrantIsNoOp() {
        var m = unit(1); var target = user(20, RoleName.STAFF, m);
        lockUsers(user(10, RoleName.MEDICAL, m), target); catalog(STAFF_CODE);
        when(userPermissionRepo.existsById(new UserPermissionId(20,7))).thenReturn(true);
        service.grantPermission(10, 20, STAFF_CODE);
        verify(userPermissionRepo, never()).saveAndFlush(any(UserPermission.class));
        verifyNoInteractions(refreshTokenRepo);
        assertEquals(0, target.getTokenVersion());
    }
    @Test void revokeStaffPermissionInvalidatesTokens() {
        var m = unit(1); var target = user(20, RoleName.STAFF, m);
        lockUsers(user(10, RoleName.MEDICAL, m), target); catalog(STAFF_CODE);
        var id = new UserPermissionId(20,7);
        when(userPermissionRepo.existsById(id)).thenReturn(true);
        service.revokePermission(10, 20, STAFF_CODE);
        verify(userPermissionRepo).deleteById(id);
        verify(refreshTokenRepo).revokeAllByUserId(eq(20), any(Instant.class));
        assertEquals(1, target.getTokenVersion());
    }
    @Test void selfGrantAndSelfRevokeAreDeniedBeforeDatabaseAccess() {
        assertThrows(AccessDeniedException.class, () -> service.grantPermission(10, 10, ADMIN_CODE));
        assertThrows(AccessDeniedException.class, () -> service.revokePermission(10, 10, ADMIN_CODE));
        verifyNoInteractions(permissionRepo, userRepo, userPermissionRepo, refreshTokenRepo);
    }
    @Test void staffCannotDelegate() {
        var m = unit(1); lockUsers(user(10, RoleName.STAFF, m), user(20, RoleName.STAFF, m));
        assertThrows(AccessDeniedException.class, () -> service.grantPermission(10, 20, STAFF_CODE));
    }
    @Test void adminWithoutDelegationPermissionIsDenied() {
        lockUsers(user(10, RoleName.ADMIN, null), user(20, RoleName.ADMIN, null));
        assertThrows(AccessDeniedException.class, () -> service.grantPermission(10, 20, ADMIN_CODE));
    }
    @Test void adminCannotDelegatePermissionNotHeld() {
        var actor = user(10, RoleName.ADMIN, null);
        lockUsers(actor, user(20, RoleName.ADMIN, null)); allow(actor, GUARD);
        assertThrows(AccessDeniedException.class, () -> service.grantPermission(10, 20, ADMIN_CODE));
    }
    @Test void adminCanDelegateHeldPermission() {
        var actor = user(10, RoleName.ADMIN, null);
        lockUsers(actor, user(20, RoleName.ADMIN, null)); allow(actor, GUARD); allow(actor, ADMIN_CODE); catalog(ADMIN_CODE);
        service.grantPermission(10, 20, ADMIN_CODE);
        verify(userPermissionRepo).saveAndFlush(any(UserPermission.class));
    }
    @Test void lastFullAdminCannotLosePermission() {
        var actor = user(10, RoleName.ADMIN, null); var target = user(20, RoleName.ADMIN, null);
        lockUsers(actor, target); allow(actor, GUARD); allow(actor, ADMIN_CODE); catalog(ADMIN_CODE);
        when(userPermissionRepo.existsById(new UserPermissionId(20,7))).thenReturn(true); fullAdmins(List.of());
        assertThrows(IllegalArgumentException.class, () -> service.revokePermission(10, 20, ADMIN_CODE));
        verifyNoInteractions(refreshTokenRepo);
        assertEquals(0, target.getTokenVersion());
        // Mockito kiểm tra nhánh từ chối, không chứng minh rollback thật của MySQL.
    }
    @Test void revokeAdminPermissionWhenAnotherFullAdminRemains() {
        var actor = user(10, RoleName.ADMIN, null);
        lockUsers(actor, user(20, RoleName.ADMIN, null)); allow(actor, GUARD); allow(actor, ADMIN_CODE); catalog(ADMIN_CODE);
        when(userPermissionRepo.existsById(new UserPermissionId(20,7))).thenReturn(true); fullAdmins(List.of(10));
        service.revokePermission(10, 20, ADMIN_CODE);
        verify(refreshTokenRepo).revokeAllByUserId(eq(20), any(Instant.class));
    }
    @Test void cannotGrantToFormerStaff() {
        var m = unit(1); var target = user(20, RoleName.STAFF, m);
        target.getEmployee().setEmploymentStatus(EmploymentStatus.LEFT);
        lockUsers(user(10, RoleName.MEDICAL, m), target);
        assertThrows(IllegalArgumentException.class, () -> service.grantPermission(10, 20, STAFF_CODE));
    }
    @Test void suspendedUnitDeniesHeldPermission() {
        var m = unit(1); m.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        when(userRepo.findByIdWithRole(20)).thenReturn(Optional.of(user(20, RoleName.STAFF, m)));
        assertFalse(service.hasPermission(20, STAFF_CODE));
        verifyNoInteractions(userPermissionRepo);
    }
    @Test void activeStaffWithPermissionIsAccepted() {
        var staff = user(20, RoleName.STAFF, unit(1));
        when(userRepo.findByIdWithRole(20)).thenReturn(Optional.of(staff)); allow(staff, STAFF_CODE);
        assertTrue(service.hasPermission(20, STAFF_CODE));
    }
    @Test void userCannotHaveDirectPermissionEvenWithInvalidDatabaseRow() {
        when(userRepo.findByIdWithRole(20)).thenReturn(Optional.of(user(20, RoleName.USER, null)));
        assertFalse(service.hasPermission(20, STAFF_CODE));
        verifyNoInteractions(userPermissionRepo);
    }
    @Test void ordinaryUserHasEmptyDirectPermissionList() {
        when(userRepo.findByIdWithRole(20)).thenReturn(Optional.of(user(20, RoleName.USER, null)));
        assertTrue(service.getGrantedPermissions(20, 20).isEmpty());
        verifyNoInteractions(userPermissionRepo);
    }

    @Test void medicalHasEmptyDirectPermissionList() {
        when(userRepo.findByIdWithRole(20)).thenReturn(Optional.of(user(20, RoleName.MEDICAL, unit(1))));
        assertTrue(service.getGrantedPermissions(20, 20).isEmpty());
        verifyNoInteractions(userPermissionRepo);
    }

    @Test void adminCanReadOwnGrantedPermissionsWithoutDelegationPermission() {
        User actor = user(10, RoleName.ADMIN, null);
        Permission p = permission(ADMIN_CODE);
        when(userRepo.findByIdWithRole(10)).thenReturn(Optional.of(actor));
        when(userPermissionRepo.findByUser_UserIdOrderByPermission_PermissionCodeAsc(10))
                .thenReturn(List.of(new UserPermission(actor, p)));
        var result = service.getGrantedPermissions(10, 10);
        assertEquals(1, result.size());
        assertEquals(ADMIN_CODE.name(), result.get(0).permissionCode());
    }
}