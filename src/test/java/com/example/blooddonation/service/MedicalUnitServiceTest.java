package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalUnitApprovalRequest;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.MedicalUnitServiceImpl;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MedicalUnitServiceTest {
    @Mock MedicalUnitRepository medicalUnitRepo;
    @Mock EmployeeRepository employeeRepo;
    @Mock UserRepository userRepo;
    @Mock RefreshTokenRepository refreshTokenRepo;
    @Mock EntityManager entityManager;
    @Mock NotificationWriter notifications;
    @InjectMocks MedicalUnitServiceImpl service;
    private User owner, admin;
    private Employee reviewer;
    private MedicalUnit unit;

    @BeforeEach void setup() {
        admin = user(1, RoleName.ADMIN, UserStatus.ACTIVE);
        reviewer = new Employee(); reviewer.setEmployeeId(101); reviewer.setUser(admin);
        reviewer.setEmploymentStatus(EmploymentStatus.ACTIVE); admin.setEmployee(reviewer);
        owner = user(2, RoleName.MEDICAL, UserStatus.PENDING_APPROVAL);
        unit = new MedicalUnit(); unit.setMedicalUnitId(3); unit.setUser(owner); owner.setMedicalUnit(unit);
    }
    private User user(int id, RoleName roleName, UserStatus status) {
        User u = new User(); Role r = new Role(); r.setRoleName(roleName); u.setRole(r);
        u.setUserId(id); u.setUserStatus(status); u.setEmailVerified(true); u.setPasswordHash("hash");
        return u;
    }
    private void stubReviewer() {
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(admin));
        when(employeeRepo.findByUser_UserId(1)).thenReturn(Optional.of(reviewer));
    }
    private void stubUnit(List<Integer> staffIds) {
        stubReviewer();
        when(medicalUnitRepo.findOwnerId(3)).thenReturn(Optional.of(2));
        when(employeeRepo.findUserIdsByMedicalUnitId(3)).thenReturn(staffIds);
        when(userRepo.findByIdForUpdate(2)).thenReturn(Optional.of(owner));
        when(medicalUnitRepo.findById(3)).thenReturn(Optional.of(unit));
    }
    private MedicalUnitApprovalRequest request(MedicalUnitReviewDecision decision) {
        return new MedicalUnitApprovalRequest(decision, "Lý do kiểm thử");
    }
    @Test void approvesVerifiedMedicalAndStoresEmployeeReviewer() {
        stubUnit(List.of()); when(medicalUnitRepo.hasVerificationDocument(3)).thenReturn(true);
        var result = service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.APPROVE));
        assertEquals(ApprovalStatus.APPROVED, result.approvalStatus());
        assertEquals(MedicalUnitStatus.ACTIVE, result.medicalUnitStatus());
        assertEquals(UserStatus.ACTIVE, owner.getUserStatus());
        assertSame(reviewer, unit.getReviewer()); assertEquals(101, result.reviewerId());
        assertNotNull(unit.getReviewedAt()); assertEquals("Lý do kiểm thử", unit.getReviewReason());
        verify(refreshTokenRepo).revokeAllByUserId(eq(2), any(Instant.class));
    }
    @Test void cannotApproveBeforeOtp() {
        stubUnit(List.of()); owner.setUserStatus(UserStatus.PENDING_EMAIL); owner.setEmailVerified(false);
        assertThrows(ResponseStatusException.class, () -> service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.APPROVE)));
        assertEquals(ApprovalStatus.PENDING, unit.getApprovalStatus());
        verifyNoInteractions(refreshTokenRepo);
    }
    @Test void cannotApproveWithoutDocument() {
        stubUnit(List.of());
        assertThrows(ResponseStatusException.class, () -> service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.APPROVE)));
        verifyNoInteractions(refreshTokenRepo);
    }
    @Test void rejectsPendingMedical() {
        stubUnit(List.of()); service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.REJECT));
        assertEquals(UserStatus.REJECTED, owner.getUserStatus());
        assertEquals(ApprovalStatus.REJECTED, unit.getApprovalStatus());
        assertEquals(MedicalUnitStatus.INACTIVE, unit.getMedicalUnitStatus());
    }
    @Test void suspendsUnitAndRevokesOwnerAndStaffWithoutChangingAccountStatus() {
        stubUnit(List.of(4)); User staff = user(4, RoleName.STAFF, UserStatus.LOCKED);
        when(userRepo.findByIdForUpdate(4)).thenReturn(Optional.of(staff));
        owner.setUserStatus(UserStatus.ACTIVE); unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.SUSPEND));
        assertEquals(ApprovalStatus.APPROVED, unit.getApprovalStatus());
        assertEquals(MedicalUnitStatus.SUSPENDED, unit.getMedicalUnitStatus());
        assertEquals(UserStatus.ACTIVE, owner.getUserStatus()); assertEquals(UserStatus.LOCKED, staff.getUserStatus());
        assertEquals(1, owner.getTokenVersion()); assertEquals(1, staff.getTokenVersion());
        verify(refreshTokenRepo).revokeAllByUserId(eq(2), any(Instant.class));
        verify(refreshTokenRepo).revokeAllByUserId(eq(4), any(Instant.class));
    }
    @Test void reactivationDoesNotUnlockPreviouslyLockedAccount() {
        stubUnit(List.of()); owner.setUserStatus(UserStatus.LOCKED);
        unit.setApprovalStatus(ApprovalStatus.APPROVED); unit.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.REACTIVATE));
        assertTrue(unit.isOperational()); assertEquals(UserStatus.LOCKED, owner.getUserStatus());
    }
    @Test void rejectsAdminWithoutEmployee() {
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(admin));
        when(employeeRepo.findByUser_UserId(1)).thenReturn(Optional.empty());
        assertThrows(AccessDeniedException.class, () -> service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.APPROVE)));
        verifyNoInteractions(medicalUnitRepo, refreshTokenRepo);
    }
    @Test void rejectsStaffReviewer() {
        admin.getRole().setRoleName(RoleName.STAFF);
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(admin));
        assertThrows(AccessDeniedException.class, () -> service.reviewUnit(3, 1, request(MedicalUnitReviewDecision.APPROVE)));
        verifyNoInteractions(medicalUnitRepo, refreshTokenRepo, employeeRepo);
    }
    @Test void pendingListUsesVerifiedPendingApprovalQuery() {
        when(medicalUnitRepo.findReadyForReview(ApprovalStatus.PENDING, UserStatus.PENDING_APPROVAL, RoleName.MEDICAL))
                .thenReturn(List.of(unit));
        assertEquals(1, service.getPendingUnits().size());
    }
}