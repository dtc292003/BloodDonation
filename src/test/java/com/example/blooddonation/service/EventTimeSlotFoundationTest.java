package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EventTimeSlotFoundationTest {
    @Mock EventTimeSlotRepository slotRepo;
    @Mock DonationEventRepository eventRepo;
    @Mock UserRepository userRepo;
    @Mock EventRegistrationRepository registrationRepo;
    @Mock EntityManager entityManager;
    @Mock DonationLocationRepository locationRepo;
    @Mock PermissionService permissionService;
    @InjectMocks EventTimeSlotServiceImpl service;
    static final int UID = 44, UNIT = 4, EVENT = 10, LOC = 1;
    static final List<EventApprovalStatus> HOLDING = List.of(EventApprovalStatus.PENDING, EventApprovalStatus.APPROVED);
    LocalDateTime start;
    DonationEvent event;
    DonationLocation location;
    @BeforeEach void fixture() {
        start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(3).atTime(8, 0);
        MedicalUnit unit = new MedicalUnit(); unit.setMedicalUnitId(UNIT);
        unit.setApprovalStatus(ApprovalStatus.APPROVED); unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        event = new DonationEvent(); event.setEventId(EVENT); event.setMedicalUnit(unit);
        event.setApprovalStatus(EventApprovalStatus.PENDING); event.setEventStatus(EventStatus.DRAFT);
        event.setStartDateTime(start.minusHours(1)); event.setEndDateTime(start.plusHours(5));
        event.setRegistrationCloseAt(start.minusDays(1)); event.setCapacity(100);
        location = new DonationLocation(); location.setLocationId(LOC);
        location.setLocationStatus(LocationStatus.ACTIVE);
        location.setLocationName("Test"); location.setAddress("Test");
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    void actor(RoleName name) {
        Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject("44").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
        Role role = new Role(); role.setRoleName(name);
        User user = new User(); user.setUserId(UID); user.setRole(role);
        user.setEmailVerified(true); user.setUserStatus(UserStatus.ACTIVE);
        if (name == RoleName.MEDICAL) user.setMedicalUnit(event.getMedicalUnit());
        else if (name == RoleName.STAFF) {
            Employee employee = new Employee(); employee.setMedicalUnit(event.getMedicalUnit());
            employee.setEmploymentStatus(EmploymentStatus.ACTIVE); user.setEmployee(employee);
        }
        when(userRepo.findByIdWithRole(UID)).thenReturn(Optional.of(user));
    }
    void eventLock() { when(eventRepo.findByIdForUpdate(EVENT)).thenReturn(Optional.of(event)); }
    void locationLock() { when(locationRepo.findByIdForUpdate(LOC)).thenReturn(Optional.of(location)); }
    void holds(List<EventTimeSlot> slots) {
        when(slotRepo.findHeldSlots(LOC, start.toLocalDate().atStartOfDay(),
                start.toLocalDate().plusDays(1).atStartOfDay(), HOLDING, EventStatus.CANCELLED)).thenReturn(slots);
    }
    void saveOk() {
        when(slotRepo.save(any(EventTimeSlot.class))).thenAnswer(i -> {
            EventTimeSlot s = i.getArgument(0); s.setSlotId(20); return s;
        });
    }
    CreateEventTimeSlotRequest request() { return new CreateEventTimeSlotRequest(EVENT, LOC, start, start.plusHours(1), 20); }
    EventTimeSlot other(Integer eventId, LocalDateTime from, LocalDateTime to) {
        DonationEvent e = new DonationEvent(); e.setEventId(eventId);
        EventTimeSlot s = new EventTimeSlot(); s.setSlotId(99); s.setEvent(e); s.setLocation(location);
        s.setStartAt(from); s.setEndAt(to); s.setCapacity(10); s.setSlotStatus(SlotStatus.CLOSED); return s;
    }
    void status(HttpStatus expected, Runnable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, action::run).getStatusCode());
    }
    @Test void medicalCreatesSlotWithLocationAndCapacity() {
        actor(RoleName.MEDICAL); eventLock(); locationLock(); holds(List.of()); saveOk();
        EventTimeSlotResponse response = service.createSlot(request());
        assertEquals(LOC, response.locationId()); assertEquals(20, response.capacity());
        InOrder order = inOrder(eventRepo, locationRepo, slotRepo);
        order.verify(eventRepo).findByIdForUpdate(EVENT); order.verify(locationRepo).findByIdForUpdate(LOC);
        order.verify(slotRepo).findHeldSlots(eq(LOC), any(), any(), eq(HOLDING), eq(EventStatus.CANCELLED));
    }
    @Test void staffWithPermissionCreates() {
        actor(RoleName.STAFF); when(permissionService.hasPermission(UID, PermissionCode.STAFF_MANAGE_EVENTS)).thenReturn(true);
        eventLock(); locationLock(); holds(List.of()); saveOk(); assertEquals(LOC, service.createSlot(request()).locationId());
    }
    @Test void staffWithoutPermissionRejected() {
        actor(RoleName.STAFF); when(permissionService.hasPermission(UID, PermissionCode.STAFF_MANAGE_EVENTS)).thenReturn(false);
        status(HttpStatus.FORBIDDEN, () -> service.createSlot(request())); verifyNoInteractions(eventRepo, locationRepo);
    }
    @Test void inactiveLocationRejected() {
        actor(RoleName.MEDICAL); eventLock(); locationLock(); location.setLocationStatus(LocationStatus.INACTIVE);
        status(HttpStatus.BAD_REQUEST, () -> service.createSlot(request())); verify(slotRepo, never()).save(any());
    }
    @Test void anotherEventSameDayRejectedEvenWithoutOverlapAndClosed() {
        actor(RoleName.MEDICAL); eventLock(); locationLock(); holds(List.of(other(99, start.plusHours(2), start.plusHours(3))));
        status(HttpStatus.CONFLICT, () -> service.createSlot(request())); verify(slotRepo, never()).save(any());
    }
    @Test void sameEventOverlapRejected() {
        actor(RoleName.MEDICAL); eventLock(); locationLock(); holds(List.of(other(EVENT, start.plusMinutes(30), start.plusHours(2))));
        status(HttpStatus.CONFLICT, () -> service.createSlot(request()));
    }
    @Test void adjacentSlotsAllowed() {
        actor(RoleName.MEDICAL); eventLock(); locationLock(); EventTimeSlot adjacent = other(EVENT, start.plusHours(1), start.plusHours(2));
        holds(List.of(adjacent)); when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(EVENT)).thenReturn(List.of(adjacent)); saveOk();
        assertEquals(20, service.createSlot(request()).capacity());
    }
    @Test void crossMidnightRejected() {
        actor(RoleName.MEDICAL); eventLock();
        status(HttpStatus.BAD_REQUEST, () -> service.createSlot(new CreateEventTimeSlotRequest(EVENT, LOC, start, start.plusDays(1), 20)));
        verifyNoInteractions(locationRepo);
    }
    @Test void deadlineMustBeBeforeSlot() {
        actor(RoleName.MEDICAL); eventLock(); event.setRegistrationCloseAt(start);
        status(HttpStatus.BAD_REQUEST, () -> service.createSlot(request())); verifyNoInteractions(locationRepo);
    }
    @Test void capacityAliasUsesSameField() {
        EventTimeSlot slot = new EventTimeSlot(); slot.setMaxParticipants(25);
        assertEquals(25, slot.getCapacity()); slot.setCapacity(30); assertEquals(30, slot.getMaxParticipants());
    }
}