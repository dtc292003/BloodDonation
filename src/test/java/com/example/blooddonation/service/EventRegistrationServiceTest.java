package com.example.blooddonation.service;

import com.example.blooddonation.dto.CreateEventRegistrationRequest;
import jakarta.persistence.EntityManager;
import com.example.blooddonation.service.impl.EventRegistrationServiceImpl;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.repository.*;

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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EventRegistrationServiceTest {

    private EventRegistration createRegistration() {

        User user = new User();
        user.setUserId(USER_ID);

        DonationEvent event = new DonationEvent();
        event.setEventId(EVENT_ID);
        event.setEventName("Ngày hội hiến máu");

        EventTimeSlot slot = new EventTimeSlot();
        slot.setSlotId(SLOT_ID);
        slot.setEvent(event);
        slot.setStartAt(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(2));
        slot.setEndAt(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(2).plusHours(1));

        EventRegistration registration = new EventRegistration();
        registration.setRegistrationId(10);
        Citizen citizen = new Citizen();
        citizen.setCitizenId(CITIZEN_ID);
        citizen.setUser(user);
        DonorProfile donor = new DonorProfile();
        donor.setDonorProfileId(DONOR_ID);
        donor.setCitizen(citizen);
        registration.setDonorProfile(donor);
        registration.setEvent(event);
        registration.setSlot(slot);
        registration.setRegistrationStatus(
                EventRegistrationStatus.APPROVED
        );
        registration.setQrCodeToken("old-qr-token");
        registration.setRegisteredAt(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1));

        return registration;
    }


    @Mock
    private EventRegistrationRepository registrationRepo;

    @Mock
    private DonationEventRepository eventRepo;

    @Mock
    private EventTimeSlotRepository slotRepo;

    @Mock
    private DonorProfileRepository donorRepo;

    @Mock
    private CitizenRepository citizenRepo;

    @Mock
    private HealthProfileRepository healthRepo;

    @Mock
    private UserRepository userRepo;

    @Mock
    private DonationCooldownService cooldownService;

    @Mock
    private EntityManager entityManager;

    @Mock
    private PermissionService permissionService;

    @Mock NotificationWriter notifications;
    @InjectMocks
    private EventRegistrationServiceImpl registrationService;

    private static final Integer USER_ID = 23;
    private static final Integer EVENT_ID = 1;
    private static final Integer SLOT_ID = 3;
    private static final Integer DONOR_ID = 5;
    private static final Integer CITIZEN_ID = 4;

    // Giả lập USER đang đăng nhập bằng JWT
    private void mockAuthenticatedUser() {

        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(String.valueOf(USER_ID))
                .build();

        SecurityContextHolder.getContext()
                .setAuthentication(
                        new JwtAuthenticationToken(jwt, List.of())
                );

        Role role = new Role();
        role.setRoleName(RoleName.USER);

        User user = new User();
        user.setUserId(USER_ID);
        user.setRole(role);
        user.setUserStatus(UserStatus.ACTIVE);
        user.setEmailVerified(true);
        user.setDateOfBirth(
                java.time.LocalDate.of(2003, 9, 2)
        );

        when(userRepo.findByIdWithRole(USER_ID))
                .thenReturn(Optional.of(user));
    }

    // Giả lập sự kiện và khung giờ hợp lệ
    private EventTimeSlot mockValidEventAndSlot() {

        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        DonationEvent event = new DonationEvent();
        event.setEventId(EVENT_ID);
        MedicalUnit unit = new MedicalUnit();
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        event.setMedicalUnit(unit);
        event.setEventName("Ngay hoi hien mau");
        event.setApprovalStatus(EventApprovalStatus.APPROVED);
        event.setEventStatus(EventStatus.OPEN);
        event.setStartDateTime(now.plusDays(2));
        event.setEndDateTime(
                now.plusDays(2).plusHours(6)
        );
        event.setRegistrationDeadline(now.plusDays(1));

        when(eventRepo.findByIdForUpdate(EVENT_ID))
                .thenReturn(Optional.of(event));

        EventTimeSlot slot = new EventTimeSlot();
        slot.setSlotId(SLOT_ID);
        DonationLocation location = new DonationLocation();
        location.setLocationStatus(LocationStatus.ACTIVE);
        slot.setLocation(location);
        slot.setEvent(event);
        slot.setStartAt(
                now.plusDays(2).plusHours(1)
        );
        slot.setEndAt(
                now.plusDays(2).plusHours(2)
        );
        slot.setCapacity(20);
        slot.setSlotStatus(SlotStatus.OPEN);

        when(slotRepo.findBySlotIdAndEvent_EventId(
                SLOT_ID, EVENT_ID
        )).thenReturn(Optional.of(slot));

        return slot;
    }

    // Chỉ stub Citizen trong các test đi tới bước tìm hồ sơ người hiến.
    private DonorProfile mockDonor() {
        User user = new User();
        user.setUserId(USER_ID);
        Citizen citizen = new Citizen();
        citizen.setCitizenId(CITIZEN_ID);
        citizen.setUser(user);
        DonorProfile donor = new DonorProfile();
        donor.setDonorProfileId(DONOR_ID);
        donor.setCitizen(citizen);

        when(citizenRepo.findByUser_UserId(USER_ID))
                .thenReturn(Optional.of(citizen));
        when(donorRepo.findByCitizen_CitizenId(CITIZEN_ID))
                .thenReturn(Optional.of(donor));
        return donor;
    }

    // Giả lập hồ sơ người hiến hợp lệ
    private void mockValidDonorAndHealth() {

        DonorProfile donor = mockDonor();

        HealthProfile health = new HealthProfile();
        health.setDonorProfile(donor);
        health.setHeightCm(BigDecimal.valueOf(165));
        health.setWeightKg(BigDecimal.valueOf(55));

        when(healthRepo.findByDonorProfile_DonorProfileId(
                DONOR_ID
        )).thenReturn(Optional.of(health));

        var cooldown =
                new DonationCooldownService.CooldownResult(
                        true,
                        false,
                        null,
                        null,
                        null,
                        "Chưa có lịch sử hiến máu"
                );

        when(cooldownService.checkCooldown(DONOR_ID))
                .thenReturn(cooldown);
    }

    // Test 1: USER đăng ký thành công
    @Test
    void registerSuccessfully() {

        mockAuthenticatedUser();
        mockValidEventAndSlot();
        mockValidDonorAndHealth();

        when(registrationRepo
                .findByEvent_EventIdAndDonorProfile_DonorProfileId(
                        EVENT_ID, DONOR_ID
                )).thenReturn(Optional.empty());

        when(registrationRepo
                .countBySlot_SlotIdAndRegistrationStatusIn(
                        SLOT_ID,
                        EventRegistrationStatus.OCCUPYING_STATUSES
                )).thenReturn(0L);

        when(registrationRepo.saveAndFlush(
                any(EventRegistration.class)
        )).thenAnswer(invocation ->
                invocation.getArgument(0)
        );

        var request = new CreateEventRegistrationRequest(
                EVENT_ID, SLOT_ID
        );

        var result = registrationService.register(request);

        assertNotNull(result);
        assertEquals(USER_ID, result.userId());
        assertEquals(DONOR_ID, result.donorProfileId());
        assertEquals(EVENT_ID, result.eventId());
        assertEquals(SLOT_ID, result.SlotId());

        assertEquals(EventRegistrationStatus.PENDING, result.registrationStatus());
        assertNull(result.qrCodeToken());
    }

    @Test
    void missingCitizenPreventsRegistration() {
        mockAuthenticatedUser();
        mockValidEventAndSlot();
        when(citizenRepo.findByUser_UserId(USER_ID)).thenReturn(Optional.empty());

        var request = new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID);
        assertThrows(IllegalStateException.class, () -> registrationService.register(request));
        org.mockito.Mockito.verifyNoInteractions(donorRepo, healthRepo, cooldownService, registrationRepo);
    }

    // Test 2: USER đăng ký trùng sự kiện
    @Test
    void duplicateRegistration() {

        mockAuthenticatedUser();
        mockValidEventAndSlot();
        mockValidDonorAndHealth();

        EventRegistration existing = new EventRegistration();
        existing.setRegistrationStatus(
                EventRegistrationStatus.APPROVED
        );

        when(registrationRepo
                .findByEvent_EventIdAndDonorProfile_DonorProfileId(
                        EVENT_ID, DONOR_ID
                )).thenReturn(Optional.of(existing));

        var request = new CreateEventRegistrationRequest(
                EVENT_ID, SLOT_ID
        );

        assertThrows(
                DuplicateResourceException.class,
                () -> registrationService.register(request)
        );
    }

    // Xóa Authentication sau mỗi bài test
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void eventNotApprovedShouldBeRejected() {

        // Giả lập USER đã đăng nhập
        mockAuthenticatedUser();

        // Tạo sự kiện chưa được ADMIN duyệt
        DonationEvent event = new DonationEvent();
        event.setEventId(EVENT_ID);
        event.setApprovalStatus(EventApprovalStatus.PENDING);
        event.setEventStatus(EventStatus.OPEN);

        when(eventRepo.findByIdForUpdate(EVENT_ID))
                .thenReturn(Optional.of(event));

        CreateEventRegistrationRequest request =
                new CreateEventRegistrationRequest(
                        EVENT_ID,
                        SLOT_ID
                );

        // Kiểm tra Service từ chối đăng ký
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.register(request)
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );
    }

    @Test
    void slotAtCapacityShouldBeRejected() {

        // 1. Giả lập USER hợp lệ
        mockAuthenticatedUser();

        // 2. Sự kiện và khung giờ hợp lệ
        mockValidEventAndSlot();

        // 3. Hồ sơ sức khỏe và Cooldown hợp lệ
        mockValidDonorAndHealth();

        // 4. USER chưa đăng ký sự kiện
        when(registrationRepo
                .findByEvent_EventIdAndDonorProfile_DonorProfileId(
                        EVENT_ID, DONOR_ID
                )).thenReturn(Optional.empty());

        // 5. Khung giờ đã đủ 20/20 người
        when(registrationRepo
                .countBySlot_SlotIdAndRegistrationStatusIn(
                        SLOT_ID,
                        EventRegistrationStatus.OCCUPYING_STATUSES
                )).thenReturn(20L);

        CreateEventRegistrationRequest request =
                new CreateEventRegistrationRequest(
                        EVENT_ID,
                        SLOT_ID
                );

        // 6. Kiểm tra Service từ chối đăng ký
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.register(request)
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Khung giờ đã hết chỗ",
                exception.getReason()
        );
    }

    @Test
    void eventRegistrationClosedShouldBeRejected() {

        // 1. USER hợp lệ
        mockAuthenticatedUser();

        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        // 2. Tạo sự kiện đã được duyệt
        DonationEvent event = new DonationEvent();
        event.setEventId(EVENT_ID);
        event.setApprovalStatus(EventApprovalStatus.APPROVED);
        event.setEventStatus(EventStatus.OPEN);

        // Sự kiện diễn ra trong tương lai
        event.setStartDateTime(now.plusDays(2));
        event.setEndDateTime(
                now.plusDays(2).plusHours(6)
        );

        // Nhưng thời gian đăng ký đã kết thúc
        event.setRegistrationDeadline(now.minusDays(1));

        when(eventRepo.findByIdForUpdate(EVENT_ID))
                .thenReturn(Optional.of(event));

        CreateEventRegistrationRequest request =
                new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID);

        // 3. Kiểm tra Service từ chối đăng ký
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.register(request)
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Sự kiện đã đóng đăng ký",
                exception.getReason()
        );
    }


    @Test
    void donorNotEnoughCooldownShouldBeRejected() {

        // 1. USER hợp lệ
        mockAuthenticatedUser();

        // 2. Sự kiện và khung giờ hợp lệ
        mockValidEventAndSlot();

        // 3. Giả lập DonorProfile
        DonorProfile donor = mockDonor();

        // 4. Giả lập HealthProfile hợp lệ
        HealthProfile health = new HealthProfile();
        health.setDonorProfile(donor);
        health.setHeightCm(BigDecimal.valueOf(165));
        health.setWeightKg(BigDecimal.valueOf(55));

        when(healthRepo.findByDonorProfile_DonorProfileId(DONOR_ID))
                .thenReturn(Optional.of(health));

        // 5. Giả lập chưa đủ Cooldown
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        var cooldown = new DonationCooldownService.CooldownResult(
                false,
                false,
                now.minusDays(30),
                DonationType.WHOLE_BLOOD,
                now.plusDays(54),
                "Chưa đủ khoảng nghỉ hiến máu"
        );

        when(cooldownService.checkCooldown(DONOR_ID))
                .thenReturn(cooldown);

        CreateEventRegistrationRequest request =
                new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID);

        // 6. Kiểm tra Service từ chối
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.register(request)
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Chưa đủ khoảng nghỉ hiến máu tại ngày tham gia",
                exception.getReason()
        );
    }

    // Test 7: Hủy đăng ký thành công
    @Test
    void cancelRegistrationSuccessfully() {

        mockAuthenticatedUser();

        EventRegistration registration = createRegistration();

        when(registrationRepo.findById(10))
                .thenReturn(Optional.of(registration));
        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(registration.getEvent()));

        when(registrationRepo.saveAndFlush(
                any(EventRegistration.class)
        )).thenAnswer(invocation -> invocation.getArgument(0));

        var result = registrationService.cancelRegistration(10);

        assertEquals(
                EventRegistrationStatus.CANCELLED,
                result.registrationStatus()
        );

        assertNotNull(result.cancelledAt());
        assertNull(result.qrCodeToken());
        var order = inOrder(eventRepo, entityManager, registrationRepo);
        order.verify(eventRepo).findByIdForUpdate(EVENT_ID);
        order.verify(entityManager).refresh(registration);
        order.verify(registrationRepo).saveAndFlush(registration);
    }

    // Test 8: Không được hủy đăng ký của người khác
    @Test
    void cancelOtherUserRegistrationShouldBeForbidden() {

        mockAuthenticatedUser();

        EventRegistration registration = createRegistration();
        registration.getDonorProfile().getCitizen().getUser().setUserId(99);

        when(registrationRepo.findById(10))
                .thenReturn(Optional.of(registration));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.cancelRegistration(10)
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    // Test 9: Không được hủy sau khi check-in
    @Test
    void cancelCheckedInRegistrationShouldBeRejected() {

        mockAuthenticatedUser();

        EventRegistration registration = createRegistration();
        registration.setRegistrationStatus(EventRegistrationStatus.CHECKED_IN);

        when(registrationRepo.findById(10))
                .thenReturn(Optional.of(registration));
        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(registration.getEvent()));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.cancelRegistration(10)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    // Test 10: Không được hủy khi khung giờ đã bắt đầu
    @Test
    void cancelAfterSlotStartedShouldBeRejected() {

        mockAuthenticatedUser();

        EventRegistration registration = createRegistration();
        registration.getSlot().setStartAt(
                LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusMinutes(1)
        );

        when(registrationRepo.findById(10))
                .thenReturn(Optional.of(registration));
        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(registration.getEvent()));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.cancelRegistration(10)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    // Test 11: Không được hủy đăng ký đã hủy
    @Test
    void cancelAlreadyCancelledRegistrationShouldBeRejected() {

        mockAuthenticatedUser();

        EventRegistration registration = createRegistration();
        registration.setRegistrationStatus(
                EventRegistrationStatus.CANCELLED
        );

        when(registrationRepo.findById(10))
                .thenReturn(Optional.of(registration));
        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(registration.getEvent()));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.cancelRegistration(10)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
    }

    @Test
    void getMyRegistrationsWhenEmpty() {

        // 1. Giả lập USER đang đăng nhập
        mockAuthenticatedUser();

        // 2. Repository trả về danh sách rỗng
        when(registrationRepo
                .findByDonorProfile_Citizen_User_UserIdOrderByRegisteredAtDesc(USER_ID))
                .thenReturn(List.of());

        // 3. Gọi Service
        var result = registrationService.getMyRegistrations();

        // 4. Kiểm tra
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    void getMyRegistrationsSuccessfully() {

        // 1. Giả lập USER đang đăng nhập
        mockAuthenticatedUser();

        // 2. Đăng ký thứ nhất - mới nhất
        EventRegistration registration1 = createRegistration();
        registration1.setRegistrationId(11);
        registration1.setRegisteredAt(
                LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1)
        );
        registration1.setRegistrationStatus(
                EventRegistrationStatus.APPROVED
        );

        // 3. Đăng ký thứ hai - đã hủy
        EventRegistration registration2 = createRegistration();
        registration2.setRegistrationId(10);
        registration2.setRegisteredAt(
                LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(5)
        );
        registration2.setRegistrationStatus(
                EventRegistrationStatus.CANCELLED
        );

        // 4. Giả lập Repository trả về mới nhất trước
        when(registrationRepo
                .findByDonorProfile_Citizen_User_UserIdOrderByRegisteredAtDesc(USER_ID))
                .thenReturn(
                        List.of(registration1, registration2)
                );

        // 5. Gọi Service
        var result = registrationService.getMyRegistrations();

        // 6. Kiểm tra số lượng
        assertEquals(2, result.size());

        // 7. Kiểm tra đăng ký mới nhất
        assertEquals(
                Integer.valueOf(11),
                result.get(0).registrationId()
        );

        assertEquals(
                EventRegistrationStatus.APPROVED,
                result.get(0).registrationStatus()
        );

        // 8. Kiểm tra đăng ký đã hủy
        assertEquals(
                Integer.valueOf(10),
                result.get(1).registrationId()
        );

        assertEquals(
                EventRegistrationStatus.CANCELLED,
                result.get(1).registrationStatus()
        );

        // 9. Kiểm tra quyền sở hữu dữ liệu trả về
        assertEquals(USER_ID, result.get(0).userId());
        assertEquals(USER_ID, result.get(1).userId());
    }

    // Hạn đăng ký là bắt buộc: không cho đăng ký nếu dữ liệu legacy bị thiếu.
    @Test
    void missingRegistrationDeadlineShouldBeRejected() {
        mockAuthenticatedUser();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));

        DonationEvent event = new DonationEvent();
        event.setEventId(EVENT_ID);
        event.setApprovalStatus(EventApprovalStatus.APPROVED);
        event.setEventStatus(EventStatus.OPEN);
        event.setStartDateTime(now.plusDays(2));
        event.setEndDateTime(now.plusDays(2).plusHours(6));
        event.setRegistrationDeadline(null);

        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(event));

        var request = new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID);
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> registrationService.register(request)
        );
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("Sự kiện đã đóng đăng ký", exception.getReason());
        org.mockito.Mockito.verifyNoInteractions(
                slotRepo, citizenRepo, donorRepo, healthRepo, cooldownService, registrationRepo
        );
    }


    @Test
    void missingDonorPreventsRegistration() {
        mockAuthenticatedUser();
        mockValidEventAndSlot();
        Citizen citizen = new Citizen();
        citizen.setCitizenId(CITIZEN_ID);
        when(citizenRepo.findByUser_UserId(USER_ID)).thenReturn(Optional.of(citizen));
        when(donorRepo.findByCitizen_CitizenId(CITIZEN_ID)).thenReturn(Optional.empty());
        var exception = assertThrows(ResponseStatusException.class,
                () -> registrationService.register(new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID)));
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        org.mockito.Mockito.verifyNoInteractions(healthRepo, cooldownService, registrationRepo);
    }

    @Test
    void pendingRegistrationCanBeCancelled() {
        mockAuthenticatedUser();
        EventRegistration registration = createRegistration();
        registration.setRegistrationStatus(EventRegistrationStatus.PENDING);
        registration.setQrCodeToken(null);
        when(registrationRepo.findById(10)).thenReturn(Optional.of(registration));
        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(registration.getEvent()));
        when(registrationRepo.saveAndFlush(registration)).thenReturn(registration);
        assertEquals(EventRegistrationStatus.CANCELLED, registrationService.cancelRegistration(10).registrationStatus());
        assertNull(registration.getQrCodeToken());
    }

    @Test
    void cancelledRegistrationCanBeReusedWithoutQr() {
        mockAuthenticatedUser();
        mockValidEventAndSlot();
        mockValidDonorAndHealth();
        EventRegistration old = createRegistration();
        old.setRegistrationStatus(EventRegistrationStatus.CANCELLED);
        old.setCancelledAt(LocalDateTime.now().minusDays(1));
        old.setNotes("old notes");
        Employee reviewer = new Employee(); reviewer.setEmployeeId(11);
        old.setReviewedByEmployee(reviewer);
        old.setReviewedAt(LocalDateTime.now().minusDays(1));
        old.setReviewReason("old review");
        when(registrationRepo.findByEvent_EventIdAndDonorProfile_DonorProfileId(EVENT_ID, DONOR_ID))
                .thenReturn(Optional.of(old));
        when(registrationRepo.countBySlot_SlotIdAndRegistrationStatusIn(SLOT_ID,
                EventRegistrationStatus.OCCUPYING_STATUSES)).thenReturn(0L);
        when(registrationRepo.saveAndFlush(old)).thenReturn(old);
        var response = registrationService.register(new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID));
        assertEquals(10, response.registrationId());
        assertEquals(EventRegistrationStatus.PENDING, response.registrationStatus());
        assertNull(response.qrCodeToken());
        assertNull(response.cancelledAt());
        assertNull(response.notes());
        assertNull(response.reviewedByEmployeeId());
        assertNull(response.reviewedAt());
        assertNull(response.reviewReason());
        assertNull(response.checkedInByEmployeeId());
    }

    @Test
    void cancelMustRecheckStatusAfterEventLock() {
        mockAuthenticatedUser();
        EventRegistration registration = createRegistration();
        when(registrationRepo.findById(10)).thenReturn(Optional.of(registration));
        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(registration.getEvent()));
        doAnswer(invocation -> {
            registration.setRegistrationStatus(EventRegistrationStatus.CHECKED_IN);
            return null;
        }).when(entityManager).refresh(registration);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> registrationService.cancelRegistration(10)).getStatusCode());
        verify(registrationRepo, never()).saveAndFlush(any());
    }

    @Test
    void occupyingStatusesAreExactlyTheThreeHoldingStates() {
        assertEquals(java.util.Set.of(EventRegistrationStatus.PENDING,
                        EventRegistrationStatus.APPROVED, EventRegistrationStatus.CHECKED_IN),
                EventRegistrationStatus.OCCUPYING_STATUSES);
    }
    @Test
    void inactiveOrganizingUnitBlocksDirectRegistration() {
        mockAuthenticatedUser();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        DonationEvent event = new DonationEvent();
        event.setEventId(EVENT_ID);
        event.setApprovalStatus(EventApprovalStatus.APPROVED);
        event.setEventStatus(EventStatus.OPEN);
        event.setStartDateTime(now.plusDays(2));
        event.setEndDateTime(now.plusDays(2).plusHours(3));
        event.setRegistrationDeadline(now.plusDays(1));
        MedicalUnit unit = new MedicalUnit();
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.INACTIVE);
        event.setMedicalUnit(unit);
        when(eventRepo.findByIdForUpdate(EVENT_ID)).thenReturn(Optional.of(event));
        var exception = assertThrows(ResponseStatusException.class,
                () -> registrationService.register(new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID)));
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("Đơn vị tổ chức sự kiện không hoạt động", exception.getReason());
        verifyNoInteractions(slotRepo, citizenRepo, donorRepo, healthRepo, cooldownService, registrationRepo);
    }

    @Test
    void inactiveLocationBlocksDirectRegistration() {
        mockAuthenticatedUser();
        EventTimeSlot slot = mockValidEventAndSlot();
        slot.getLocation().setLocationStatus(LocationStatus.INACTIVE);
        var exception = assertThrows(ResponseStatusException.class,
                () -> registrationService.register(new CreateEventRegistrationRequest(EVENT_ID, SLOT_ID)));
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("Địa điểm hiến máu không hoạt động", exception.getReason());
        verifyNoInteractions(citizenRepo, donorRepo, healthRepo, cooldownService, registrationRepo);
    }
}