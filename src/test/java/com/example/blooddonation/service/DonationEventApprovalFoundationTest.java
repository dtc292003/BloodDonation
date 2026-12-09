package com.example.blooddonation.service;

import com.example.blooddonation.dto.DonationEventResponse;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.DonationEventApprovalServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DonationEventApprovalFoundationTest {
    @Mock DonationEventRepository eventRepo;
    @Mock EventTimeSlotRepository slotRepo;
    @Mock DonationLocationRepository locationRepo;
    @Mock UserRepository userRepo;
    @Mock PermissionService permissionService;
    @Mock NotificationWriter notifications;
    @InjectMocks DonationEventApprovalServiceImpl service;
    private static final int ADMIN_UID = 13, ADMIN_EMP = 1, EVENT = 20;

    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    private User admin() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .subject(String.valueOf(ADMIN_UID)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, java.util.List.of()));
        Role role = new Role(); role.setRoleName(RoleName.ADMIN);
        User user = new User(); user.setUserId(ADMIN_UID); user.setRole(role);
        user.setUserStatus(UserStatus.ACTIVE); user.setEmailVerified(true);
        Employee e = new Employee(); e.setEmployeeId(ADMIN_EMP); e.setUser(user);
        e.setEmploymentStatus(EmploymentStatus.ACTIVE); user.setEmployee(e);
        when(userRepo.findByIdWithRole(ADMIN_UID)).thenReturn(Optional.of(user));
        return user;
    }

    private User authorizedAdmin() {
        User user = admin();
        when(permissionService.hasPermission(ADMIN_UID, PermissionCode.ADMIN_REVIEW_EVENTS))
                .thenReturn(true);
        return user;
    }

    private DonationEvent pending() {
        DonationEvent d = new DonationEvent(); d.setEventId(EVENT);
        MedicalUnit unit = new MedicalUnit(); unit.setMedicalUnitId(4);
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        User medical = new User(); medical.setUserId(44); unit.setUser(medical);
        d.setMedicalUnit(unit);
        LocalDateTime start = java.time.LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(3).atTime(8, 0);
        d.setStartDateTime(start); d.setEndDateTime(start.plusHours(4));
        d.setRegistrationDeadline(start.minusDays(1));
        d.setDonationType(DonationType.WHOLE_BLOOD);
        d.setApprovalStatus(EventApprovalStatus.PENDING); d.setEventStatus(EventStatus.DRAFT);
        when(eventRepo.findByIdForUpdate(EVENT)).thenReturn(Optional.of(d));
        return d;
    }

    @Test void approveStoresEmployeeAndReviewTime() {
        User admin = authorizedAdmin(); DonationEvent d = pending();
        EventTimeSlot slot = slot(d, 9, LocationStatus.ACTIVE);
        when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(EVENT)).thenReturn(List.of(slot));
        when(locationRepo.findByIdForUpdate(9)).thenReturn(Optional.of(slot.getLocation()));
        when(eventRepo.saveAndFlush(d)).thenReturn(d);
        DonationEventResponse r = service.approveEvent(EVENT);
        assertEquals(EventApprovalStatus.APPROVED, r.approvalStatus());
        assertEquals(EventStatus.OPEN, r.eventStatus());
        assertSame(admin.getEmployee(), d.getReviewedByEmployee());
        assertEquals(ADMIN_EMP, r.reviewedByEmployeeId()); assertNotNull(r.reviewedAt());
        assertEquals(44, r.createdByUserId()); assertNull(r.createdByEmployeeId());
        assertNull(r.reviewReason());
    }

    @Test void rejectStoresReasonAndEmployee() {
        authorizedAdmin(); DonationEvent d = pending();
        when(eventRepo.saveAndFlush(d)).thenReturn(d);
        DonationEventResponse r = service.rejectEvent(EVENT, "  Thieu ho so  ");
        assertEquals(EventApprovalStatus.REJECTED, r.approvalStatus());
        assertEquals(EventStatus.DRAFT, r.eventStatus());
        assertEquals(ADMIN_EMP, r.reviewedByEmployeeId());
        assertNotNull(r.reviewedAt()); assertEquals("Thieu ho so", r.reviewReason());
        verifyNoInteractions(locationRepo);
    }

    @Test void legacyRejectWithoutReasonFailsClosed() {
        authorizedAdmin();
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.rejectEvent(EVENT)).getStatusCode());
        verifyNoInteractions(eventRepo, slotRepo);
    }

    @Test void adminWithoutPermissionCannotApprove() {
        admin();
        when(permissionService.hasPermission(ADMIN_UID, PermissionCode.ADMIN_REVIEW_EVENTS))
                .thenReturn(false);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.approveEvent(EVENT)).getStatusCode());
        verifyNoInteractions(eventRepo, slotRepo);
    }

    @Test void adminWithoutEmployeeCannotReview() {
        admin().setEmployee(null);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.approveEvent(EVENT)).getStatusCode());
        verifyNoInteractions(permissionService, eventRepo, slotRepo);
    }

    @Test void missingDonationTypeCannotApprove() {
        authorizedAdmin(); DonationEvent d = pending(); d.setDonationType(null);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.approveEvent(EVENT)).getStatusCode());
        verify(eventRepo, never()).saveAndFlush(any());
        assertNull(d.getReviewedByEmployee());
    }

    @Test void eventWithoutSlotsCannotApprove() {
        authorizedAdmin(); DonationEvent d = pending();
        when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(EVENT)).thenReturn(List.of());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.approveEvent(EVENT)).getStatusCode());
        verify(eventRepo, never()).saveAndFlush(any());
        assertNull(d.getReviewedByEmployee());
    }

    private EventTimeSlot slot(DonationEvent d, int locationId, LocationStatus status) {
        DonationLocation loc = new DonationLocation(); loc.setLocationId(locationId); loc.setLocationStatus(status);
        EventTimeSlot slot = new EventTimeSlot(); slot.setEvent(d); slot.setLocation(loc);
        slot.setStartAt(d.getStartDateTime()); slot.setEndAt(d.getStartDateTime().plusHours(1));
        slot.setCapacity(50); slot.setSlotStatus(SlotStatus.OPEN); return slot;
    }

    @Test void eventWithInactiveLocationCannotBeApproved() {
        authorizedAdmin(); DonationEvent d = pending();
        EventTimeSlot s = slot(d, 9, LocationStatus.INACTIVE);
        when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(EVENT)).thenReturn(List.of(s));
        when(locationRepo.findByIdForUpdate(9)).thenReturn(Optional.of(s.getLocation()));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.approveEvent(EVENT)).getStatusCode());
        verify(eventRepo, never()).saveAndFlush(any()); assertNull(d.getReviewedByEmployee());
    }

    @Test void parallelSlotsAtDifferentLocationsCanApprove() {
        authorizedAdmin(); DonationEvent d = pending();
        EventTimeSlot a = slot(d, 9, LocationStatus.ACTIVE), b = slot(d, 10, LocationStatus.ACTIVE);
        when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(EVENT)).thenReturn(List.of(a,b));
        when(locationRepo.findByIdForUpdate(9)).thenReturn(Optional.of(a.getLocation()));
        when(locationRepo.findByIdForUpdate(10)).thenReturn(Optional.of(b.getLocation()));
        when(eventRepo.saveAndFlush(d)).thenReturn(d);
        assertEquals(100L, service.approveEvent(EVENT).totalCapacity());
        var order = inOrder(eventRepo, locationRepo);
        order.verify(eventRepo).findByIdForUpdate(EVENT);
        order.verify(locationRepo).findByIdForUpdate(9); order.verify(locationRepo).findByIdForUpdate(10);
    }

    @Test void approvalRechecksOtherEventReservation() {
        authorizedAdmin(); DonationEvent d = pending();
        EventTimeSlot a = slot(d, 9, LocationStatus.ACTIVE);
        DonationEvent other = new DonationEvent(); other.setEventId(99); other.setStartDateTime(d.getStartDateTime().plusHours(2));
        EventTimeSlot b = slot(other, 9, LocationStatus.ACTIVE);
        when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(EVENT)).thenReturn(List.of(a));
        when(locationRepo.findByIdForUpdate(9)).thenReturn(Optional.of(a.getLocation()));
        var day = a.getStartAt().toLocalDate().atStartOfDay();
        when(slotRepo.findHeldSlots(9, day, day.plusDays(1),
                List.of(EventApprovalStatus.PENDING, EventApprovalStatus.APPROVED), EventStatus.CANCELLED)).thenReturn(List.of(b));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.approveEvent(EVENT)).getStatusCode());
        verify(eventRepo, never()).saveAndFlush(any());
    }
}