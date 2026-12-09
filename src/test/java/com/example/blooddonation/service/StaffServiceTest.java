package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.StaffServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StaffServiceTest {
    private static final PermissionCode CHECK = PermissionCode.STAFF_CHECK_IN;
    private static final PermissionCode REVIEW = PermissionCode.STAFF_REVIEW_REGISTRATIONS;
    @Mock UserRepository userRepo;
    @Mock RoleRepository roleRepo;
    @Mock EmployeeRepository employeeRepo;
    @Mock PermissionRepository permissionRepo;
    @Mock PermissionService permissionService;
    @Mock EmployeeService employeeService;
    @Mock RefreshTokenRepository refreshTokenRepo;
    @Mock PasswordEncoder passwordEncoder;
    @Mock ApplicationEventPublisher publisher;
    @InjectMocks StaffServiceImpl service;
    private User actor;
    private MedicalUnit unit;
    private User target;
    private Employee employee;

    @BeforeEach void setup() {
        actor = user(10, RoleName.MEDICAL);
        unit = new MedicalUnit(); unit.setMedicalUnitId(1);
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        unit.setUser(actor); actor.setMedicalUnit(unit);
        target = user(20, RoleName.STAFF);
        employee = new Employee(); employee.setEmployeeId(30);
        employee.setEmployeeCode("STAFF-20"); employee.setPosition("Nhân viên");
        employee.setUser(target); employee.setMedicalUnit(unit);
        employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
        target.setEmployee(employee);
    }

    private User user(int id, RoleName name) {
        User u = new User(); u.setUserId(id); u.setRole(role(name));
        u.setEmailVerified(true); u.setUserStatus(UserStatus.ACTIVE);
        u.setEmail("staff@example.com"); return u;
    }
    private Role role(RoleName name) { Role r = new Role(); r.setRoleName(name); return r; }
    private Permission permission(PermissionCode code) {
        Permission p = new Permission(); p.setPermissionId(code.ordinal()+1);
        p.setPermissionCode(code.name()); p.setAllowedRole(code.getAllowedRole());
        p.setPermissionName(code.getPermissionName()); return p;
    }
    private PermissionResponse response(PermissionCode code) { return PermissionResponse.from(permission(code)); }
    private void guard() {
        var code = PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS;
        when(permissionRepo.findByCodeForUpdate(code.name())).thenReturn(Optional.of(permission(code)));
    }
    private void actorLock() { guard(); when(userRepo.findByIdForUpdate(10)).thenReturn(Optional.of(actor)); }
    private void targetLock() {
        actorLock();
        when(employeeRepo.findUserIdByEmployeeId(30)).thenReturn(Optional.of(20));
        when(userRepo.findByIdForUpdate(20)).thenReturn(Optional.of(target));
        when(employeeRepo.findByUser_UserId(20)).thenReturn(Optional.of(employee));
    }
    private void catalog(PermissionCode code) {
        when(permissionRepo.findByPermissionCode(code.name())).thenReturn(Optional.of(permission(code)));
    }
    private void createMocks() {
        when(roleRepo.findByRoleName(RoleName.STAFF)).thenReturn(Optional.of(role(RoleName.STAFF)));
        when(passwordEncoder.encode(anyString())).thenReturn("encoded");
        when(userRepo.saveAndFlush(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0); u.setUserId(20); return u;
        });
        when(employeeRepo.saveAndFlush(any(Employee.class))).thenAnswer(i -> {
            Employee e = i.getArgument(0); e.setEmployeeId(30); return e;
        });
    }

    @Test void createsStaffWithTwoPermissionsAndPublishesOnlyAfterWrites() {
        actorLock(); catalog(CHECK); catalog(REVIEW); createMocks();
        var result = service.createStaff(10, new CreateStaffRequest(" STAFF@Example.com ", List.of(CHECK, REVIEW)));
        var userCap = ArgumentCaptor.forClass(User.class);
        verify(userRepo).saveAndFlush(userCap.capture());
        User u = userCap.getValue();
        assertEquals("staff@example.com", u.getEmail());
        assertEquals(RoleName.STAFF, u.getRole().getRoleName());
        assertEquals(UserStatus.PENDING_EMAIL, u.getUserStatus());
        assertFalse(u.getEmailVerified()); assertTrue(u.isMustChangePassword());
        assertEquals("encoded", u.getPasswordHash()); assertNull(u.getFullName());
        assertTrue(u.getTemporaryPasswordExpiresAt().isAfter(LocalDateTime.now().plusHours(23)));
        assertEquals(unit, u.getEmployee().getMedicalUnit());
        assertEquals("STAFF-20", result.employee().employeeCode());
        assertEquals(30, result.employee().employeeId());
        verify(permissionService).grantPermission(10, 20, CHECK);
        verify(permissionService).grantPermission(10, 20, REVIEW);
        var cap = ArgumentCaptor.forClass(StaffTemporaryPasswordEvent.class);
        verify(publisher).publishEvent(cap.capture());
        assertEquals(u.getEmail(), cap.getValue().toEmail());
        assertNotEquals("encoded", cap.getValue().temporaryPassword());
        verify(passwordEncoder).encode(cap.getValue().temporaryPassword());
        var order = inOrder(userRepo, employeeRepo, permissionService, publisher);
        order.verify(userRepo).saveAndFlush(any(User.class));
        order.verify(employeeRepo).saveAndFlush(any(Employee.class));
        // Enum order: REVIEW trước CHECK.
        order.verify(permissionService).grantPermission(10, 20, REVIEW);
        order.verify(permissionService).grantPermission(10, 20, CHECK);
        order.verify(publisher).publishEvent(any(StaffTemporaryPasswordEvent.class));
    }

    @Test void allowsEmptyInitialPermissions() {
        actorLock(); createMocks();
        assertEquals(30, service.createStaff(10, new CreateStaffRequest("staff@example.com", List.of())).employee().employeeId());
        verifyNoInteractions(permissionService);
        verify(publisher).publishEvent(any(StaffTemporaryPasswordEvent.class));
    }

    @Test void rejectsDuplicateEmail() {
        actorLock();
        when(userRepo.existsByEmail("staff@example.com")).thenReturn(true);
        assertThrows(DuplicateResourceException.class, () -> service.createStaff(10,
                new CreateStaffRequest("STAFF@example.com", List.of())));
        verifyNoInteractions(employeeRepo, roleRepo, permissionService, publisher, passwordEncoder);
    }

    @Test void rejectsAdminPermissionAndDuplicatesBeforeWriting() {
        assertThrows(IllegalArgumentException.class, () -> service.createStaff(10,
                new CreateStaffRequest("staff@example.com", List.of(PermissionCode.ADMIN_REVIEW_EVENTS))));
        assertThrows(IllegalArgumentException.class, () -> service.createStaff(10,
                new CreateStaffRequest("staff@example.com", List.of(CHECK,CHECK))));
        verifyNoInteractions(userRepo, permissionRepo, employeeRepo, publisher);
    }

    @Test void deniesSuspendedMedical() {
        actorLock(); unit.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        assertThrows(AccessDeniedException.class, () -> service.createStaff(10,
                new CreateStaffRequest("staff@example.com", List.of())));
        verifyNoInteractions(employeeRepo, roleRepo, permissionService, publisher);
    }

    @Test void grantFailureDoesNotPublishMailEvent() {
        actorLock(); catalog(CHECK); createMocks();
        doThrow(new IllegalArgumentException("grant failed")).when(permissionService).grantPermission(10,20,CHECK);
        assertThrows(IllegalArgumentException.class, () -> service.createStaff(10,
                new CreateStaffRequest("staff@example.com", List.of(CHECK))));
        verifyNoInteractions(publisher);
        // Mockito không chứng minh rollback DB; kiểm thử transaction thật ở mục 5.
    }

    @Test void replacesPermissionsByDifference() {
        targetLock(); catalog(CHECK);
        when(permissionService.getGrantedPermissions(10,20))
                .thenReturn(List.of(response(REVIEW)), List.of(response(CHECK)));
        var result = service.replaceStaffPermissions(10,30,new StaffPermissionsRequest(List.of(CHECK)));
        assertEquals(CHECK.name(), result.get(0).permissionCode());
        verify(permissionService).revokePermission(10,20,REVIEW);
        verify(permissionService).grantPermission(10,20,CHECK);
    }

    @Test void unchangedPermissionsDoNotRevokeOrGrant() {
        targetLock(); catalog(CHECK);
        when(permissionService.getGrantedPermissions(10,20)).thenReturn(List.of(response(CHECK)));
        service.replaceStaffPermissions(10,30,new StaffPermissionsRequest(List.of(CHECK)));
        verify(permissionService, never()).grantPermission(anyInt(),anyInt(),any());
        verify(permissionService, never()).revokePermission(anyInt(),anyInt(),any());
    }

    @Test void crossUnitMutationDenied() {
        targetLock(); MedicalUnit other = new MedicalUnit(); other.setMedicalUnitId(2);
        employee.setMedicalUnit(other);
        assertThrows(AccessDeniedException.class, () -> service.replaceStaffPermissions(10,30,
                new StaffPermissionsRequest(List.of(CHECK))));
        verifyNoInteractions(permissionService, publisher);
    }

    @Test void formerEmployeeCannotReceiveNewPermissions() {
        targetLock(); catalog(CHECK); employee.setEmploymentStatus(EmploymentStatus.LEFT);
        when(permissionService.getGrantedPermissions(10,20)).thenReturn(List.of());
        assertThrows(IllegalArgumentException.class, () -> service.replaceStaffPermissions(10,30,
                new StaffPermissionsRequest(List.of(CHECK))));
        verify(permissionService, never()).grantPermission(anyInt(),anyInt(),any());
    }

    @Test void pendingStaffCanReceiveNewTemporaryPassword() {
        targetLock(); target.setUserStatus(UserStatus.PENDING_EMAIL); target.setEmailVerified(false);
        target.setMustChangePassword(true); target.setTemporaryPasswordExpiresAt(LocalDateTime.now().minusHours(1));
        when(passwordEncoder.encode(anyString())).thenReturn("new-hash");
        var result = service.reissueTemporaryPassword(10,30);
        assertEquals("new-hash", target.getPasswordHash()); assertEquals(1,target.getTokenVersion());
        assertTrue(result.temporaryPasswordExpiresAt().isAfter(LocalDateTime.now()));
        verify(refreshTokenRepo).revokeAllByUserId(eq(20),any(Instant.class));
        verify(publisher).publishEvent(any(StaffTemporaryPasswordEvent.class));
        verifyNoInteractions(permissionService);
    }

    @Test void cannotReissueForActivatedStaff() {
        targetLock();
        assertThrows(IllegalArgumentException.class, () -> service.reissueTemporaryPassword(10,30));
        verifyNoInteractions(passwordEncoder, publisher, refreshTokenRepo);
    }

    @Test void reissueCooldownPreventsImmediateRepeat() {
        targetLock(); target.setUserStatus(UserStatus.PENDING_EMAIL); target.setEmailVerified(false);
        target.setMustChangePassword(true); target.setTemporaryPasswordExpiresAt(LocalDateTime.now().plusHours(24));
        assertThrows(IllegalArgumentException.class, () -> service.reissueTemporaryPassword(10,30));
        verifyNoInteractions(passwordEncoder, publisher, refreshTokenRepo);
    }

    @Test void readsCatalogOnlyForOperationalMedical() {
        when(userRepo.findByIdWithRole(10)).thenReturn(Optional.of(actor));
        when(permissionService.getCatalog(AllowedRole.STAFF)).thenReturn(List.of(response(CHECK)));
        assertEquals(CHECK.name(), service.getStaffCatalog(10).get(0).permissionCode());
        unit.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        assertThrows(AccessDeniedException.class, () -> service.getStaffCatalog(10));
        verify(permissionService, times(1)).getCatalog(AllowedRole.STAFF);
    }
}