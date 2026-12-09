package com.example.blooddonation.service;

import com.example.blooddonation.dto.CheckInRequest;
import com.example.blooddonation.dto.ReviewEventRegistrationRequest;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.EventRegistrationServiceImpl;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RegistrationReviewServiceTest {
    @Mock EventRegistrationRepository registrationRepo;
    @Mock DonationEventRepository eventRepo;
    @Mock EventTimeSlotRepository slotRepo;
    @Mock DonorProfileRepository donorRepo;
    @Mock CitizenRepository citizenRepo;
    @Mock HealthProfileRepository healthRepo;
    @Mock UserRepository userRepo;
    @Mock DonationCooldownService cooldownService;
    @Mock EntityManager entityManager;
    @Mock PermissionService permissionService;
    @Mock NotificationWriter notifications;
    @InjectMocks EventRegistrationServiceImpl service;

    private static final int STAFF_USER = 50, EMPLOYEE = 12, UNIT = 4, EVENT = 1, REG = 10;
    private User actor;
    private Employee employee;
    private DonationEvent event;
    private EventRegistration registration;
    private EventTimeSlot slot;
    private final ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");

    @BeforeEach void setup() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .subject(String.valueOf(STAFF_USER)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
        Role role = new Role(); role.setRoleName(RoleName.STAFF);
        actor = new User(); actor.setUserId(STAFF_USER); actor.setRole(role);
        actor.setUserStatus(UserStatus.ACTIVE); actor.setEmailVerified(true);
        actor.setMustChangePassword(false);
        MedicalUnit unit = new MedicalUnit(); unit.setMedicalUnitId(UNIT);
        unit.setApprovalStatus(ApprovalStatus.APPROVED); unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        employee = new Employee(); employee.setEmployeeId(EMPLOYEE); employee.setUser(actor);
        employee.setEmploymentStatus(EmploymentStatus.ACTIVE); employee.setMedicalUnit(unit);
        actor.setEmployee(employee);
        when(userRepo.findByIdWithRole(STAFF_USER)).thenReturn(Optional.of(actor));

        LocalDateTime now = LocalDateTime.now(zone);
        event = new DonationEvent(); event.setEventId(EVENT); event.setMedicalUnit(unit);
        event.setEventName("Test event"); event.setApprovalStatus(EventApprovalStatus.APPROVED);
        event.setEventStatus(EventStatus.OPEN); event.setStartDateTime(now.plusHours(2));
        event.setEndDateTime(now.plusHours(6)); event.setRegistrationDeadline(now.minusMinutes(5));
        slot = new EventTimeSlot(); slot.setSlotId(3); slot.setEvent(event);
        slot.setStartAt(now.plusHours(3)); slot.setEndAt(now.plusHours(4)); slot.setSlotStatus(SlotStatus.OPEN);
        slot.setCapacity(1);
        User donorUser = new User(); donorUser.setUserId(34);
        Citizen citizen = new Citizen(); citizen.setCitizenId(4); citizen.setUser(donorUser);
        DonorProfile donor = new DonorProfile(); donor.setDonorProfileId(1); donor.setCitizen(citizen);
        registration = new EventRegistration(); registration.setRegistrationId(REG);
        registration.setEvent(event); registration.setSlot(slot); registration.setDonorProfile(donor);
        registration.setRegistrationStatus(EventRegistrationStatus.PENDING);
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    private void allow(PermissionCode code) { when(permissionService.hasPermission(STAFF_USER, code)).thenReturn(true); }
    private void reviewLookup() { when(registrationRepo.findById(REG)).thenReturn(Optional.of(registration)); }
    private void lock() { when(eventRepo.findByIdForUpdate(EVENT)).thenReturn(Optional.of(event)); }
    private void save() { when(registrationRepo.saveAndFlush(registration)).thenReturn(registration); }
    private ReviewEventRegistrationRequest approve() { return new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.APPROVED, null); }
    private void assertStatus(HttpStatus status, org.junit.jupiter.api.function.Executable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action).getStatusCode());
    }
    @Test void approvalRecordsEmployeeAndCreatesQrEvenAfterRegistrationDeadline() {
        allow(PermissionCode.STAFF_REVIEW_REGISTRATIONS); reviewLookup(); lock(); save();
        var result = service.reviewRegistration(REG, approve());
        assertEquals(EventRegistrationStatus.APPROVED, result.registrationStatus());
        assertEquals(EMPLOYEE, result.reviewedByEmployeeId()); assertNotNull(result.reviewedAt());
        assertNotNull(registration.getQrCodeToken()); assertNull(result.qrCodeToken());
        verify(entityManager).refresh(registration);
        verify(registrationRepo, never()).countBySlot_SlotIdAndRegistrationStatusIn(any(), any());
    }
    @Test void rejectRecordsReasonAndReleasesCapacity() {
        allow(PermissionCode.STAFF_REVIEW_REGISTRATIONS); reviewLookup(); lock(); save();
        var result = service.reviewRegistration(REG, new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.REJECTED, "  Hồ sơ thiếu  "));
        assertEquals(EventRegistrationStatus.REJECTED, result.registrationStatus());
        assertFalse(EventRegistrationStatus.OCCUPYING_STATUSES.contains(result.registrationStatus()));
        assertEquals("Hồ sơ thiếu", result.reviewReason()); assertEquals(EMPLOYEE, result.reviewedByEmployeeId());
        assertNull(registration.getQrCodeToken());
    }
    @Test void rejectionRequiresReason() {
        allow(PermissionCode.STAFF_REVIEW_REGISTRATIONS);
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.reviewRegistration(REG, new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.REJECTED, "  ")));
        verifyNoInteractions(registrationRepo);
    }
    @Test void checkInPermissionDoesNotGrantReview() {
        assertStatus(HttpStatus.FORBIDDEN, () -> service.reviewRegistration(REG, approve()));
        verify(permissionService).hasPermission(STAFF_USER, PermissionCode.STAFF_REVIEW_REGISTRATIONS);
        verifyNoInteractions(registrationRepo);
    }
    @Test void medicalCannotReview() {
        actor.getRole().setRoleName(RoleName.MEDICAL);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.reviewRegistration(REG, approve()));
        verifyNoInteractions(permissionService, registrationRepo);
    }
    @Test void inactiveEmployeeCannotReview() {
        employee.setEmploymentStatus(EmploymentStatus.SUSPENDED);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.reviewRegistration(REG, approve()));
        verifyNoInteractions(permissionService, registrationRepo);
    }
    @Test void staffCannotReviewOtherUnit() {
        allow(PermissionCode.STAFF_REVIEW_REGISTRATIONS); reviewLookup();
        MedicalUnit other = new MedicalUnit(); other.setMedicalUnitId(99); event.setMedicalUnit(other);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.reviewRegistration(REG, approve()));
        verifyNoInteractions(eventRepo);
    }
    @Test
    void reviewUsesRefreshedStatusAfterEventLock() {
        allow(PermissionCode.STAFF_REVIEW_REGISTRATIONS);
        reviewLookup();
        lock();

        doNothing().when(entityManager).refresh(event);

        doAnswer(i -> {
            registration.setRegistrationStatus(
                    EventRegistrationStatus.CANCELLED
            );
            return null;
        }).when(entityManager).refresh(registration);

        assertStatus(
                HttpStatus.CONFLICT,
                () -> service.reviewRegistration(REG, approve())
        );

        verify(registrationRepo, never()).saveAndFlush(any());
    }
    @Test void reviewAfterSlotStartIsRejected() {
        allow(PermissionCode.STAFF_REVIEW_REGISTRATIONS); reviewLookup(); lock();
        slot.setStartAt(LocalDateTime.now(zone).minusMinutes(1));
        assertStatus(HttpStatus.CONFLICT, () -> service.reviewRegistration(REG, approve()));
        verify(registrationRepo, never()).saveAndFlush(any());
    }
    @Test void listIsScopedAndDoesNotExposeQr() {
        allow(PermissionCode.STAFF_REVIEW_REGISTRATIONS);
        registration.setRegistrationStatus(EventRegistrationStatus.APPROVED); registration.setQrCodeToken("private-qr");
        when(eventRepo.findById(EVENT)).thenReturn(Optional.of(event));
        when(registrationRepo.findByEvent_EventIdOrderByRegisteredAtDescRegistrationIdDesc(EVENT)).thenReturn(List.of(registration));
        assertNull(service.getRegistrationsByEvent(EVENT).get(0).qrCodeToken());
        assertEquals("private-qr", registration.getQrCodeToken());
    }
    private void checkInFixture() {
        registration.setRegistrationStatus(EventRegistrationStatus.APPROVED);
        registration.setQrCodeToken("qr");
        event.setStartDateTime(LocalDateTime.now(zone).plusMinutes(5));
        event.setEndDateTime(LocalDateTime.now(zone).plusHours(3));
        slot.setStartAt(LocalDateTime.now(zone).plusMinutes(10));
        slot.setEndAt(LocalDateTime.now(zone).plusHours(1));
        when(registrationRepo.findByQrCodeToken("qr")).thenReturn(Optional.of(registration));
    }
    @Test void checkInRecordsEmployeeAndConsumesQr() {
        allow(PermissionCode.STAFF_CHECK_IN); checkInFixture(); lock(); save();
        var result = service.checkIn(new CheckInRequest("qr"));
        assertEquals(EventRegistrationStatus.CHECKED_IN, result.registrationStatus());
        assertEquals(EMPLOYEE, result.checkedInByEmployeeId()); assertNotNull(result.checkedInAt());
        assertNull(registration.getQrCodeToken()); assertNull(result.qrCodeToken());
        // Dữ liệu lịch sử APPROVED không có reviewer vẫn được check-in.
        assertNull(result.reviewedByEmployeeId());
    }
    @Test void reviewPermissionDoesNotGrantCheckIn() {
        assertStatus(HttpStatus.FORBIDDEN, () -> service.checkIn(new CheckInRequest("qr")));
        verify(permissionService).hasPermission(STAFF_USER, PermissionCode.STAFF_CHECK_IN);
        verifyNoInteractions(registrationRepo);
    }
    @Test
    void consumedQrCannotBeReplayedAfterLock() {
        allow(PermissionCode.STAFF_CHECK_IN);
        checkInFixture();
        lock();

        doNothing().when(entityManager).refresh(event);

        doAnswer(i -> {
            registration.setQrCodeToken(null);
            registration.setRegistrationStatus(
                    EventRegistrationStatus.CHECKED_IN
            );
            return null;
        }).when(entityManager).refresh(registration);

        assertStatus(
                HttpStatus.NOT_FOUND,
                () -> service.checkIn(new CheckInRequest("qr"))
        );

        verify(registrationRepo, never()).saveAndFlush(any());
    }
    @Test void checkInOtherUnitIsForbidden() {
        allow(PermissionCode.STAFF_CHECK_IN); checkInFixture();
        MedicalUnit other = new MedicalUnit(); other.setMedicalUnitId(99); event.setMedicalUnit(other);
        assertStatus(HttpStatus.FORBIDDEN, () -> service.checkIn(new CheckInRequest("qr")));
        verifyNoInteractions(eventRepo);
    }
    @Test void earlyCheckInIsRejected() {
        allow(PermissionCode.STAFF_CHECK_IN); checkInFixture(); lock();
        slot.setStartAt(LocalDateTime.now(zone).plusHours(1)); slot.setEndAt(LocalDateTime.now(zone).plusHours(2));
        assertStatus(HttpStatus.CONFLICT, () -> service.checkIn(new CheckInRequest("qr")));
        verify(registrationRepo, never()).saveAndFlush(any());
    }
}