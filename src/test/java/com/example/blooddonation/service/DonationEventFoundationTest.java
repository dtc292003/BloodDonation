package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.DonationEventServiceImpl;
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
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DonationEventFoundationTest {
    @Mock DonationEventRepository eventRepo;
    @Mock UserRepository userRepo;
    @Mock EventRegistrationRepository registrationRepo;
    @Mock EventTimeSlotRepository slotRepo;
    @Mock PermissionService permissionService;
    @Mock NotificationWriter notifications;
    @InjectMocks DonationEventServiceImpl service;

    private static final int UID = 44, UNIT = 4, EMP = 12;

    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    private User actor(RoleName roleName) {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none")
                .subject(String.valueOf(UID)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, java.util.List.of()));
        Role role = new Role(); role.setRoleName(roleName);
        User user = new User(); user.setUserId(UID); user.setRole(role);
        user.setUserStatus(UserStatus.ACTIVE); user.setEmailVerified(true);
        MedicalUnit unit = new MedicalUnit(); unit.setMedicalUnitId(UNIT);
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        if (roleName == RoleName.MEDICAL) {
            unit.setUser(user); user.setMedicalUnit(unit);
        } else if (roleName == RoleName.STAFF) {
            Employee employee = new Employee(); employee.setEmployeeId(EMP);
            employee.setUser(user); employee.setMedicalUnit(unit);
            employee.setEmploymentStatus(EmploymentStatus.ACTIVE); user.setEmployee(employee);
        }
        when(userRepo.findByIdWithRole(UID)).thenReturn(Optional.of(user));
        return user;
    }

    private CreateDonationEventRequest request() {
        LocalDateTime start = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(3);
        return new CreateDonationEventRequest( "Ngay hoi hien mau", "Mo ta",
                start, start.plusHours(4), start.minusDays(1), DonationType.WHOLE_BLOOD, "https://example.invalid/banner.png");
    }

    private void mockSave() {
        when(eventRepo.saveAndFlush(any(DonationEvent.class))).thenAnswer(i -> {
            DonationEvent event = i.getArgument(0); event.setEventId(20); return event;
        });
    }

    @Test void medicalCreatorIsDerivedFromUnit() {
        actor(RoleName.MEDICAL); mockSave();
        DonationEventResponse result = service.createEvent(request());
        assertEquals(UID, result.createdByUserId());
        assertNull(result.createdByEmployeeId());
        assertEquals(DonationType.WHOLE_BLOOD, result.donationType());
        assertEquals(EventApprovalStatus.PENDING, result.approvalStatus());
        assertEquals(EventStatus.DRAFT, result.eventStatus());
        verifyNoInteractions(permissionService);
    }

    @Test void staffCreatorStoresEmployeeNotUserId() {
        actor(RoleName.STAFF);
        when(permissionService.hasPermission(UID, PermissionCode.STAFF_MANAGE_EVENTS)).thenReturn(true);
        mockSave();
        DonationEventResponse result = service.createEvent(request());
        assertEquals(EMP, result.createdByEmployeeId());
        assertEquals(UID, result.createdByUserId());
        assertEquals(UNIT, result.medicalUnitId());
    }

    @Test void staffWithoutPermissionCannotCreate() {
        actor(RoleName.STAFF);
        when(permissionService.hasPermission(UID, PermissionCode.STAFF_MANAGE_EVENTS)).thenReturn(false);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.createEvent(request())).getStatusCode());
        verifyNoInteractions(eventRepo);
    }

    @Test void citizenCannotManageEvent() {
        actor(RoleName.USER);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.createEvent(request())).getStatusCode());
        verifyNoInteractions(eventRepo, permissionService);
    }

    @Test void inactiveMedicalUnitCannotCreate() {
        User medical = actor(RoleName.MEDICAL);
        medical.getMedicalUnit().setMedicalUnitStatus(MedicalUnitStatus.INACTIVE);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.createEvent(request())).getStatusCode());
        verifyNoInteractions(eventRepo);
    }

    @Test void otherUnitCannotReadEvent() {
        actor(RoleName.MEDICAL);
        MedicalUnit other = new MedicalUnit(); other.setMedicalUnitId(99);
        DonationEvent event = new DonationEvent(); event.setMedicalUnit(other);
        when(eventRepo.findById(20)).thenReturn(Optional.of(event));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.getEventbyId(20)).getStatusCode());
    }

    @Test void temporaryPasswordCannotManageEvent() {
        User staff = actor(RoleName.STAFF); staff.setMustChangePassword(true);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.createEvent(request())).getStatusCode());
        verifyNoInteractions(eventRepo, permissionService);
    }

    @Test void draftMayHaveNoSlots() {
        actor(RoleName.MEDICAL); mockSave();
        DonationEventResponse r = service.createEvent(request());
        assertTrue(r.locationIds().isEmpty()); assertEquals(0L, r.totalCapacity());
    }

    @Test void deadlineAfterEventEndRejected() {
        actor(RoleName.MEDICAL);
        var r = request();
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.createEvent(new CreateDonationEventRequest(r.eventName(), r.description(),
                        r.startDateTime(), r.endDateTime(), r.endDateTime(), r.donationType(), r.bannerUrl()))).getStatusCode());
        verifyNoInteractions(eventRepo);
    }

    @Test void updateDeadlineCannotReachFirstSlot() {
        User user = actor(RoleName.MEDICAL);
        var r = request();
        DonationEvent e = new DonationEvent(); e.setEventId(20); e.setMedicalUnit(user.getMedicalUnit());
        e.setEventName(r.eventName()); e.setStartDateTime(r.startDateTime()); e.setEndDateTime(r.endDateTime());
        e.setRegistrationDeadline(r.registrationDeadline()); e.setDonationType(r.donationType());
        EventTimeSlot slot = new EventTimeSlot(); slot.setStartAt(r.startDateTime()); slot.setEndAt(r.startDateTime().plusHours(1));
        when(eventRepo.findByIdForUpdate(20)).thenReturn(Optional.of(e));
        when(slotRepo.findByEvent_EventIdOrderByStartAtAsc(20)).thenReturn(java.util.List.of(slot));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.updateEvent(20, new UpdateDonationEventRequest(null, null, null, null,
                        slot.getStartAt(), null, null))).getStatusCode());
        verify(eventRepo, never()).saveAndFlush(any());
    }
}