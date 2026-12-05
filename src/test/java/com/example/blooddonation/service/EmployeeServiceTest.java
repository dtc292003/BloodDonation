package com.example.blooddonation.service;

import com.example.blooddonation.dto.EmployeeUpdateRequest;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.EmployeeServiceImpl;
import org.junit.jupiter.api.BeforeEach;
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
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmployeeServiceTest {
    @Mock EmployeeRepository employeeRepo;
    @Mock UserRepository userRepo;
    @Mock RefreshTokenRepository refreshTokenRepo;
    @InjectMocks EmployeeServiceImpl service;
    private User medical;
    private User staff;
    private MedicalUnit unit;
    private Employee employee;

    private User user(int id, RoleName name) {
        User u = new User();
        Role r = new Role(); r.setRoleName(name);
        u.setUserId(id); u.setRole(r); u.setEmailVerified(true);
        u.setUserStatus(UserStatus.ACTIVE); u.setTokenVersion(4);
        return u;
    }

    @BeforeEach
    void setup() {
        medical = user(10, RoleName.MEDICAL);
        unit = new MedicalUnit(); unit.setMedicalUnitId(1);
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        unit.setUser(medical); medical.setMedicalUnit(unit);
        staff = user(20, RoleName.STAFF);
        employee = new Employee(); employee.setEmployeeId(30);
        employee.setEmployeeCode("STAFF-20"); employee.setPosition("Nhân viên");
        employee.setUser(staff); employee.setMedicalUnit(unit); staff.setEmployee(employee);
    }

    private void stubWriteLocks() {
        when(employeeRepo.findUserIdByEmployeeId(30)).thenReturn(Optional.of(20));
        when(userRepo.findByIdForUpdate(10)).thenReturn(Optional.of(medical));
        when(userRepo.findByIdForUpdate(20)).thenReturn(Optional.of(staff));
    }

    private void stubWrite() {
        stubWriteLocks();
        when(employeeRepo.findByUser_UserId(20)).thenReturn(Optional.of(employee));
    }

    @Test void listsStaffInOwnUnit() {
        when(userRepo.findByIdWithRole(10)).thenReturn(Optional.of(medical));
        when(employeeRepo.findByMedicalUnit_MedicalUnitIdAndUser_Role_RoleNameOrderByEmployeeIdAsc(
                1, RoleName.STAFF)).thenReturn(List.of(employee));
        assertEquals(30, service.getStaff(10).get(0).employeeId());
    }

    @Test void deniesOtherUnit() {
        when(userRepo.findByIdWithRole(10)).thenReturn(Optional.of(medical));
        when(employeeRepo.findById(30)).thenReturn(Optional.of(employee));
        MedicalUnit other = new MedicalUnit(); other.setMedicalUnitId(2);
        employee.setMedicalUnit(other);
        assertThrows(AccessDeniedException.class, () -> service.getStaffById(10, 30));
    }

    @Test void deniesOtherUnitMutation() {
        stubWrite();
        MedicalUnit other = new MedicalUnit(); other.setMedicalUnitId(2);
        employee.setMedicalUnit(other);
        assertThrows(AccessDeniedException.class,
                () -> service.changeEmploymentStatus(10, 30, EmploymentStatus.LEFT));
        verify(employeeRepo, never()).save(any(Employee.class));
        verifyNoInteractions(refreshTokenRepo);
    }

    @Test void deniesNonMedicalActor() {
        medical.getRole().setRoleName(RoleName.STAFF);
        when(userRepo.findByIdWithRole(10)).thenReturn(Optional.of(medical));
        assertThrows(AccessDeniedException.class, () -> service.getStaff(10));
        verifyNoInteractions(employeeRepo);
    }

    @Test void deniesSuspendedUnitMutation() {
        stubWriteLocks();
        unit.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        assertThrows(AccessDeniedException.class,
                () -> service.changeEmploymentStatus(10, 30, EmploymentStatus.LEFT));
        verifyNoInteractions(refreshTokenRepo);
    }

    @Test void updatesProfessionalProfileOnly() {
        stubWrite();
        when(employeeRepo.save(employee)).thenReturn(employee);
        var r = service.updateStaff(10, 30, new EmployeeUpdateRequest(" Điều dưỡng ", " Huyết học "));
        assertEquals("Điều dưỡng", r.position());
        assertEquals("Huyết học", r.specialization());
        assertEquals("STAFF-20", r.employeeCode());
        assertEquals(4, staff.getTokenVersion());
        verifyNoInteractions(refreshTokenRepo);
    }

    @Test void rejectsBlankPosition() {
        assertThrows(IllegalArgumentException.class,
                () -> service.updateStaff(10, 30, new EmployeeUpdateRequest(" ", null)));
        verifyNoInteractions(userRepo, employeeRepo, refreshTokenRepo);
    }

    @Test void suspendsAndRevokesWithoutChangingAccountStatus() {
        stubWrite();
        var result = service.changeEmploymentStatus(10, 30, EmploymentStatus.SUSPENDED);
        assertEquals(EmploymentStatus.SUSPENDED, result.employmentStatus());
        assertEquals(UserStatus.ACTIVE, staff.getUserStatus());
        assertEquals(5, staff.getTokenVersion());
        assertFalse(policyAllowsStaff());
        verify(refreshTokenRepo).revokeAllByUserId(eq(20), any(Instant.class));
        var order = inOrder(userRepo, employeeRepo, refreshTokenRepo);
        order.verify(userRepo).findByIdForUpdate(10);
        order.verify(userRepo).findByIdForUpdate(20);
        order.verify(employeeRepo).save(employee);
        order.verify(userRepo).save(staff);
        order.verify(refreshTokenRepo).revokeAllByUserId(eq(20), any(Instant.class));
    }

    @Test void reactivationDoesNotUnlockAccount() {
        stubWrite(); employee.setEmploymentStatus(EmploymentStatus.SUSPENDED);
        staff.setUserStatus(UserStatus.LOCKED);
        service.changeEmploymentStatus(10, 30, EmploymentStatus.ACTIVE);
        assertEquals(UserStatus.LOCKED, staff.getUserStatus());
        assertEquals(5, staff.getTokenVersion());
        verify(refreshTokenRepo).revokeAllByUserId(eq(20), any(Instant.class));
    }

    @Test void leavingLocksAccountAndKeepsEmployee() {
        stubWrite();
        var r = service.changeEmploymentStatus(10, 30, EmploymentStatus.LEFT);
        assertEquals(EmploymentStatus.LEFT, r.employmentStatus());
        assertEquals(UserStatus.LOCKED, r.userStatus());
        assertNotNull(r.leftAt());
        assertEquals(30, r.employeeId());
        assertFalse(policyAllowsStaff());
        verify(refreshTokenRepo).revokeAllByUserId(eq(20), any(Instant.class));
        verify(employeeRepo, never()).delete(any(Employee.class));
    }

    @Test void cannotReactivateFormerEmployee() {
        stubWrite(); employee.setEmploymentStatus(EmploymentStatus.LEFT);
        assertThrows(IllegalArgumentException.class,
                () -> service.changeEmploymentStatus(10, 30, EmploymentStatus.ACTIVE));
        verify(employeeRepo, never()).save(any(Employee.class));
        verifyNoInteractions(refreshTokenRepo);
    }

    @Test void sameStatusDoesNotRevokeAgain() {
        stubWrite();
        assertEquals(EmploymentStatus.ACTIVE,
                service.changeEmploymentStatus(10, 30, EmploymentStatus.ACTIVE).employmentStatus());
        verify(employeeRepo, never()).save(any(Employee.class));
        verifyNoInteractions(refreshTokenRepo);
    }

    private boolean policyAllowsStaff() {
        return com.example.blooddonation.security.AccountOperationalPolicy.allows(staff);
    }
}