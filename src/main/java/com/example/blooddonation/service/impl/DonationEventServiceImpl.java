package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.CreateDonationEventRequest;
import com.example.blooddonation.dto.DonationEventResponse;
import com.example.blooddonation.dto.UpdateDonationEventRequest;
import com.example.blooddonation.entity.DonationEvent;
import com.example.blooddonation.entity.DonationLocation;
import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.entity.EventRegistration;
import com.example.blooddonation.entity.EventTimeSlot;
import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.CheckInStatus;
import com.example.blooddonation.enums.EventApprovalStatus;
import com.example.blooddonation.enums.EventRegistrationStatus;
import com.example.blooddonation.enums.EventStatus;
import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.repository.DonationEventRepository;
import com.example.blooddonation.repository.EventRegistrationRepository;
import com.example.blooddonation.repository.EventTimeSlotRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.DonationEventService;
import com.example.blooddonation.service.PermissionService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DonationEventServiceImpl implements DonationEventService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final DonationEventRepository eventRepo;
    private final UserRepository userRepo;
    private final EntityManager entityManager;
    private final EventRegistrationRepository registrationRepo;
    private final EventTimeSlotRepository slotRepo;
    private final PermissionService permissionService;

    // =====================================================================
    // Tạo sự kiện
    // =====================================================================

    // MEDICAL hoặc STAFF có quyền tạo sự kiện. API vẫn đóng đến module slot.
    @Override
    @Transactional
    public DonationEventResponse createEvent(CreateDonationEventRequest request) {
        User actor = getCurrentEventManager();
        validateEventRequest(request);

        MedicalUnit medicalUnit = unitOf(actor);
        DonationLocation location = getValidLocation(request.locationId(), medicalUnit);

        DonationEvent event = new DonationEvent();
        event.setMedicalUnit(medicalUnit);
        event.setCreatedByEmployee(actor.getRole().getRoleName() == RoleName.STAFF
                ? actor.getEmployee() : null);
        event.setLocation(location);
        event.setEventName(request.eventName().trim());
        event.setDescription(request.description());
        event.setDonationType(request.donationType());
        event.setBannerUrl(request.bannerUrl());
        event.setStartDateTime(request.startDateTime());
        event.setEndDateTime(request.endDateTime());
        event.setRegistrationOpenAt(request.registrationOpenAt());
        event.setRegistrationCloseAt(request.registrationCloseAt());
        event.setCapacity(request.capacity());
        event.setApprovalStatus(EventApprovalStatus.PENDING);
        event.setEventStatus(EventStatus.DRAFT);

        return toResponse(eventRepo.saveAndFlush(event));
    }

    // =====================================================================
    // Xem sự kiện
    // =====================================================================

    // Giữ nguyên tên method cũ để tương thích DonationEventController hiện tại.
    @Override
    @Transactional(readOnly = true)
    public DonationEventResponse getEventbyId(Integer eventId) {
        User actor = getCurrentEventManager();
        validateId(eventId, "Event ID");

        DonationEvent event = eventRepo.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy sự kiện"));
        validateEventOwnership(event, actor);

        return toResponse(event);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DonationEventResponse> getMyEvents() {
        User actor = getCurrentEventManager();

        return eventRepo
                .findByMedicalUnit_MedicalUnitIdOrderByCreatedAtDesc(
                        unitOf(actor).getMedicalUnitId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // =====================================================================
    // Cập nhật sự kiện
    // =====================================================================

    // Cập nhật sự kiện PENDING/DRAFT; khóa event để đồng bộ với thao tác slot.
    @Override
    @Transactional
    public DonationEventResponse updateEvent(Integer eventId, UpdateDonationEventRequest request) {
        User actor = getCurrentEventManager();
        validateId(eventId, "Event ID");

        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thiếu dữ liệu cập nhật sự kiện");
        }

        DonationEvent event = eventRepo.findByIdForUpdate(eventId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy sự kiện"));
        validateEventOwnership(event, actor);

        if (event.getApprovalStatus() != EventApprovalStatus.PENDING
                || event.getEventStatus() != EventStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Chỉ được chỉnh sửa sự kiện đang chờ duyệt");
        }
        if (!event.getStartDateTime().isAfter(LocalDateTime.now(ZONE))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể chỉnh sửa sự kiện đã bắt đầu");
        }

        // --- Gộp giá trị mới với giá trị hiện có ---
        Integer locationId = request.locationId() != null
                ? request.locationId() : event.getLocation().getLocationId();
        String eventName = request.eventName() != null
                ? request.eventName().trim() : event.getEventName();
        String description = request.description() != null
                ? request.description() : event.getDescription();
        LocalDateTime startDateTime = request.startDateTime() != null
                ? request.startDateTime() : event.getStartDateTime();
        LocalDateTime endDateTime = request.endDateTime() != null
                ? request.endDateTime() : event.getEndDateTime();
        LocalDateTime registrationOpenAt = request.registrationOpenAt() != null
                ? request.registrationOpenAt() : event.getRegistrationOpenAt();
        LocalDateTime registrationCloseAt = request.registrationCloseAt() != null
                ? request.registrationCloseAt() : event.getRegistrationCloseAt();
        Integer capacity = request.capacity() != null
                ? request.capacity() : event.getCapacity();

        // --- Validate dữ liệu sau khi gộp ---
        validateBanner(request.bannerUrl());
        validateEventRequest(new CreateDonationEventRequest(
                locationId, eventName, description,
                startDateTime, endDateTime,
                registrationOpenAt, registrationCloseAt, capacity));

        DonationLocation location = getValidLocation(locationId, unitOf(actor));

        // --- Kiểm tra các slot đã tạo ---
        // Phải kiểm tra các slot đã tạo trước khi thay đổi giờ/capacity sự kiện.
        List<EventTimeSlot> slots = slotRepo.findByEvent_EventIdOrderByStartAtAsc(eventId);
        long totalSlotCapacity = 0;

        for (EventTimeSlot slot : slots) {
            if (slot.getStartAt().isBefore(startDateTime)
                    || slot.getEndAt().isAfter(endDateTime)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Thời gian mới của sự kiện không bao phủ tất cả khung giờ đã tạo");
            }
            totalSlotCapacity += slot.getMaxParticipants();
        }

        // Tính cả slot CLOSED để mở lại slot không phá vỡ giới hạn.
        if (totalSlotCapacity > capacity) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Sức chứa sự kiện không được nhỏ hơn tổng sức chứa các khung giờ");
        }

        // --- Ghi vào entity ---
        event.setLocation(location);
        event.setEventName(eventName);
        event.setDescription(description);
        if (request.donationType() != null) {
            event.setDonationType(request.donationType());
        }
        if (request.bannerUrl() != null) {
            event.setBannerUrl(request.bannerUrl());
        }
        event.setStartDateTime(startDateTime);
        event.setEndDateTime(endDateTime);
        event.setRegistrationOpenAt(registrationOpenAt);
        event.setRegistrationCloseAt(registrationCloseAt);
        event.setCapacity(capacity);

        return toResponse(eventRepo.saveAndFlush(event));
    }

    // =====================================================================
    // Hủy sự kiện
    // =====================================================================

    @Override
    @Transactional
    public DonationEventResponse cancelEvent(Integer eventId) {
        User actor = getCurrentEventManager();
        validateId(eventId, "Event ID");

        DonationEvent event = eventRepo.findByIdForUpdate(eventId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy sự kiện"));
        validateEventOwnership(event, actor);

        if (event.getEventStatus() != EventStatus.DRAFT
                && event.getEventStatus() != EventStatus.OPEN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Trạng thái sự kiện không cho phép hủy");
        }

        LocalDateTime now = LocalDateTime.now(ZONE);
        if (!event.getStartDateTime().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể hủy sự kiện đã bắt đầu");
        }

        List<EventRegistration> registrations = registrationRepo
                .findByEvent_EventIdAndRegistrationStatus(
                        eventId, EventRegistrationStatus.REGISTERED);

        // Kiểm tra hết trước, rồi mới sửa dữ liệu
        for (EventRegistration registration : registrations) {
            if (registration.getCheckInStatus() == CheckInStatus.CHECKED_IN) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể hủy sự kiện đã có người check-in");
            }
        }
        for (EventRegistration registration : registrations) {
            registration.setRegistrationStatus(EventRegistrationStatus.CANCELLED);
            registration.setCancelledAt(now);
            // Đổi token để mã QR trước đó không còn khớp dữ liệu lưu.
            registration.setQrCodeToken(UUID.randomUUID().toString());
        }

        event.setEventStatus(EventStatus.CANCELLED);

        // @Transactional tự lưu các Entity EventRegistration đang managed.
        return toResponse(eventRepo.saveAndFlush(event));
    }

    // =====================================================================
    // Xác thực / phân quyền
    // =====================================================================

    private User getCurrentEventManager() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bạn chưa đăng nhập");
        }

        final Integer userId;
        try {
            userId = Integer.valueOf(authentication.getName());
            if (userId <= 0 || !userId.toString().equals(authentication.getName())) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "JWT không hợp lệ");
        }

        User user = userRepo.findByIdWithRole(userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản"));

        RoleName role = user.getRole() == null ? null : user.getRole().getRoleName();
        if (role != RoleName.MEDICAL && role != RoleName.STAFF) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Chỉ MEDICAL hoặc STAFF có quyền được quản lý sự kiện");
        }

        if (user.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(user.getEmailVerified())
                || user.isMustChangePassword()
                || !AccountOperationalPolicy.allows(user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Tài khoản hoặc đơn vị chưa đủ điều kiện hoạt động");
        }

        if (role == RoleName.STAFF
                && !permissionService.hasPermission(userId, PermissionCode.STAFF_MANAGE_EVENTS)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Nhân viên chưa có quyền quản lý sự kiện");
        }

        return user;
    }

    private MedicalUnit unitOf(User actor) {
        return actor.getRole().getRoleName() == RoleName.MEDICAL
                ? actor.getMedicalUnit()
                : actor.getEmployee().getMedicalUnit();
    }

    private void validateEventOwnership(DonationEvent event, User actor) {
        if (event.getMedicalUnit() == null
                || !Objects.equals(
                event.getMedicalUnit().getMedicalUnitId(),
                unitOf(actor).getMedicalUnitId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Bạn không có quyền quản lý sự kiện này");
        }
    }

    // =====================================================================
    // Validate
    // =====================================================================

    private DonationLocation getValidLocation(Integer locationId, MedicalUnit medicalUnit) {
        validateId(locationId, "Location ID");

        DonationLocation location = entityManager.find(DonationLocation.class, locationId);
        if (location == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Không tìm thấy địa điểm tổ chức");
        }
        if (!Boolean.TRUE.equals(location.getIsActive())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Địa điểm tổ chức không còn hoạt động");
        }
        if (location.getMedicalUnit() != null
                && !location.getMedicalUnit().getMedicalUnitId()
                .equals(medicalUnit.getMedicalUnitId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Bạn không có quyền sử dụng địa điểm này");
        }
        return location;
    }

    private void validateEventRequest(CreateDonationEventRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thiếu dữ liệu tạo sự kiện");
        }

        validateBanner(request.bannerUrl());
        validateId(request.locationId(), "Location ID");

        String eventName = request.eventName();
        if (eventName == null || eventName.isBlank()
                || eventName.trim().length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Tên sự kiện phải có từ 1 đến 200 ký tự");
        }

        LocalDateTime start = request.startDateTime();
        LocalDateTime end = request.endDateTime();
        LocalDateTime open = request.registrationOpenAt();
        LocalDateTime close = request.registrationCloseAt();

        if (start == null || end == null
                || !start.isAfter(LocalDateTime.now(ZONE))
                || !end.isAfter(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thời gian diễn ra sự kiện không hợp lệ");
        }
        if (open == null || close == null
                || !open.isBefore(close)
                || close.isAfter(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thời gian mở và đóng đăng ký không hợp lệ");
        }
        if (request.capacity() == null || request.capacity() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Sức chứa phải lớn hơn 0");
        }
    }

    private void validateBanner(String bannerUrl) {
        if (bannerUrl != null && bannerUrl.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Banner URL tối đa 500 ký tự");
        }
    }

    private void validateId(Integer id, String fieldName) {
        if (id == null || id <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    fieldName + " không hợp lệ");
        }
    }

    // =====================================================================
    // Mapping
    // =====================================================================

    private DonationEventResponse toResponse(DonationEvent event) {
        return new DonationEventResponse(
                event.getEventId(),
                event.getMedicalUnit().getMedicalUnitId(),
                event.getLocation().getLocationId(),
                creatorUserId(event),
                event.getEventName(),
                event.getDescription(),
                event.getStartDateTime(),
                event.getEndDateTime(),
                event.getRegistrationOpenAt(),
                event.getRegistrationCloseAt(),
                event.getCapacity(),
                event.getApprovalStatus(),
                event.getEventStatus(),
                event.getCreatedAt(),
                event.getUpdatedAt(),
                employeeId(event.getCreatedByEmployee()),
                employeeId(event.getReviewedByEmployee()),
                event.getReviewedAt(),
                event.getReviewReason(),
                event.getDonationType(),
                event.getBannerUrl()
        );
    }

    private Integer employeeId(Employee employee) {
        return employee == null ? null : employee.getEmployeeId();
    }

    // Retain old response field as derived UserID, never EmployeeID.
    private Integer creatorUserId(DonationEvent event) {
        User creator = event.getCreatedByEmployee() == null
                ? event.getMedicalUnit().getUser()
                : event.getCreatedByEmployee().getUser();
        return creator == null ? null : creator.getUserId();
    }
}