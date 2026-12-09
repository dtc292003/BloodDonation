package com.example.blooddonation.service;

import com.example.blooddonation.dto.UpdateEventTimeSlotRequest;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.DonationEventServiceImpl;
import com.example.blooddonation.service.impl.EventTimeSlotServiceImpl;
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
class RegistrationCapacityFoundationTest {

    @Mock
    private NotificationWriter notifications;
    @Mock
    DonationEventRepository eventRepo;
    @Mock
    EventRegistrationRepository registrationRepo;
    @Mock
    EventTimeSlotRepository slotRepo;
    @Mock
    UserRepository userRepo;
    @Mock
    PermissionService permissionService;
    @Mock
    EntityManager entityManager;
    @Mock
    DonationLocationRepository locationRepo;
    @InjectMocks
    DonationEventServiceImpl eventService;
    @InjectMocks
    EventTimeSlotServiceImpl slotService;
    private DonationEvent event;
    private static final int EVENT = 1, SLOT = 3, USER = 44;

    @BeforeEach
    void setup() {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .subject(String.valueOf(USER)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
        Role role = new Role();
        role.setRoleName(RoleName.MEDICAL);
        User actor = new User();
        actor.setUserId(USER);
        actor.setRole(role);
        actor.setUserStatus(UserStatus.ACTIVE);
        actor.setEmailVerified(true);
        MedicalUnit unit = new MedicalUnit();
        unit.setMedicalUnitId(4);
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        unit.setUser(actor);
        actor.setMedicalUnit(unit);
        when(userRepo.findByIdWithRole(USER)).thenReturn(Optional.of(actor));
        event = new DonationEvent();
        event.setEventId(EVENT);
        event.setMedicalUnit(unit);
        event.setApprovalStatus(EventApprovalStatus.APPROVED);
        event.setEventStatus(EventStatus.OPEN);
        event.setEventName("Test event");
        LocalDateTime start = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(3);
        event.setStartDateTime(start);
        event.setEndDateTime(start.plusHours(5));
        event.setRegistrationDeadline(start.minusDays(1));
        when(eventRepo.findByIdForUpdate(EVENT)).thenReturn(Optional.of(event));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private EventRegistration registration(EventRegistrationStatus status, String qr) {
        EventRegistration r = new EventRegistration();
        r.setRegistrationStatus(status);
        r.setQrCodeToken(qr);
        return r;
    }

    @Test
    void cancelEventReleasesPendingAndApproved() {
        EventRegistration pending = registration(EventRegistrationStatus.PENDING, null);
        EventRegistration approved = registration(EventRegistrationStatus.APPROVED, "old-qr");
        when(registrationRepo.findByEvent_EventIdAndRegistrationStatusIn(EVENT,
                EventRegistrationStatus.OCCUPYING_STATUSES)).thenReturn(List.of(pending, approved));
        when(eventRepo.saveAndFlush(event)).thenReturn(event);
        when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(EVENT)).thenReturn(List.of());
        assertEquals(EventStatus.CANCELLED, eventService.cancelEvent(EVENT).eventStatus());
        for (EventRegistration r : List.of(pending, approved)) {
            assertEquals(EventRegistrationStatus.CANCELLED, r.getRegistrationStatus());
            assertNotNull(r.getCancelledAt());
            assertNull(r.getQrCodeToken());
        }
    }

    @Test
    void checkedInBlocksEventCancellationWithoutMutatingOtherRegistration() {
        EventRegistration pending = registration(EventRegistrationStatus.PENDING, null);
        EventRegistration checkedIn = registration(EventRegistrationStatus.CHECKED_IN, null);
        when(registrationRepo.findByEvent_EventIdAndRegistrationStatusIn(EVENT,
                EventRegistrationStatus.OCCUPYING_STATUSES)).thenReturn(List.of(pending, checkedIn));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> eventService.cancelEvent(EVENT)).getStatusCode());
        assertEquals(EventRegistrationStatus.PENDING, pending.getRegistrationStatus());
        assertEquals(EventStatus.OPEN, event.getEventStatus());
        verify(eventRepo, never()).saveAndFlush(any());
    }

    @Test
    void anyOccupyingRegistrationBlocksSlotChange() {
        // DRAFT is normally the only editable event; use a defensive legacy fixture.
        event.setApprovalStatus(EventApprovalStatus.PENDING);
        event.setEventStatus(EventStatus.DRAFT);
        DonationLocation location = new DonationLocation();
        location.setLocationId(1);
        EventTimeSlot slot = new EventTimeSlot();
        slot.setSlotId(SLOT);
        slot.setEvent(event);
        slot.setLocation(location);
        slot.setStartAt(event.getStartDateTime().plusHours(1));
        slot.setEndAt(slot.getStartAt().plusHours(1));
        slot.setCapacity(20);
        when(slotRepo.findById(SLOT)).thenReturn(Optional.of(slot));
        when(registrationRepo.countBySlot_SlotIdAndRegistrationStatusIn(SLOT,
                EventRegistrationStatus.OCCUPYING_STATUSES)).thenReturn(1L);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> slotService.updateSlot(SLOT, new UpdateEventTimeSlotRequest(null, null, null, 10))).getStatusCode());
        assertEquals(20, slot.getCapacity());
        verify(slotRepo, never()).save(any());
    }
}