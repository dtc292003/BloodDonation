package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.NotificationWriter;

import com.example.blooddonation.dto.CreateDonationEventRequest;
import com.example.blooddonation.dto.DonationEventResponse;
import com.example.blooddonation.dto.UpdateDonationEventRequest;
import com.example.blooddonation.entity.DonationEvent;
import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.entity.EventRegistration;
import com.example.blooddonation.entity.EventTimeSlot;
import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.entity.User;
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
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class DonationEventServiceImpl implements DonationEventService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final DonationEventRepository eventRepo;
    private final NotificationWriter notifications;
    private final UserRepository userRepo;
    private final EventRegistrationRepository registrationRepo;
    private final EventTimeSlotRepository slotRepo;
    private final PermissionService permissionService;

    // MEDICAL hoặc STAFF có quyền tạo sự kiện. API vẫn đóng trong checkpoint 04.3B.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DonationEventResponse createEvent(CreateDonationEventRequest request) {
        User actor = getCurrentEventManager();
        validateEventRequest(request);

        MedicalUnit medicalUnit = unitOf(actor);

        DonationEvent event = new DonationEvent();
        event.setMedicalUnit(medicalUnit);
        event.setCreatedByEmployee(actor.getRole().getRoleName() == RoleName.STAFF
                ? actor.getEmployee() : null);
        event.setEventName(request.eventName().trim());
        event.setDescription(request.description());
        event.setDonationType(request.donationType());
        event.setBannerUrl(request.bannerUrl());
        event.setStartDateTime(request.startDateTime());
        event.setEndDateTime(request.endDateTime());
        event.setRegistrationDeadline(request.registrationDeadline());
        event.setApprovalStatus(EventApprovalStatus.PENDING);
        event.setEventStatus(EventStatus.DRAFT);

        return toResponse(eventRepo.saveAndFlush(event));
    }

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

    // Cập nhật sự kiện PENDING/DRAFT; khóa event để đồng bộ với thao tác slot.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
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

        String eventName = request.eventName() != null
                ? request.eventName().trim() : event.getEventName();
        String description = request.description() != null
                ? request.description() : event.getDescription();
        LocalDateTime startDateTime = request.startDateTime() != null
                ? request.startDateTime() : event.getStartDateTime();
        LocalDateTime endDateTime = request.endDateTime() != null
                ? request.endDateTime() : event.getEndDateTime();
        LocalDateTime deadline = request.registrationDeadline() != null
                ? request.registrationDeadline() : event.getRegistrationDeadline();
        var donationType = request.donationType() != null
                ? request.donationType() : event.getDonationType();

        validateEventRequest(new CreateDonationEventRequest(eventName, description,
                startDateTime, endDateTime, deadline, donationType, request.bannerUrl()));

        List<EventTimeSlot> slots = slotRepo.findByEvent_EventIdOrderByStartAtAsc(eventId);
        for (EventTimeSlot slot : slots) {
            if (slot.getStartAt().isBefore(startDateTime)
                    || slot.getEndAt().isAfter(endDateTime)
                    || !deadline.isBefore(slot.getStartAt())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Thời gian hoặc hạn đăng ký mới không phù hợp với khung giờ đã tạo");
            }
        }

        event.setEventName(eventName);
        event.setDescription(description);
        if (request.donationType() != null) event.setDonationType(request.donationType());
        if (request.bannerUrl() != null) event.setBannerUrl(request.bannerUrl());
        event.setStartDateTime(startDateTime);
        event.setEndDateTime(endDateTime);
        event.setRegistrationDeadline(deadline);

        return toResponse(eventRepo.saveAndFlush(event));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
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
                .findByEvent_EventIdAndRegistrationStatusIn(
                        eventId, EventRegistrationStatus.OCCUPYING_STATUSES);
        for (EventRegistration registration : registrations) {
            if (registration.getRegistrationStatus() == EventRegistrationStatus.CHECKED_IN) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể hủy sự kiện đã có người check-in");
            }
        }
        for (EventRegistration registration : registrations) {
            registration.setRegistrationStatus(EventRegistrationStatus.CANCELLED);
            registration.setCancelledAt(now);
            // Vô hiệu hóa QR khi hủy sự kiện.
            registration.setQrCodeToken(null);
            notifications.eventCancelled(registration);
        }

        event.setEventStatus(EventStatus.CANCELLED);
        // @Transactional tự lưu các Entity EventRegistration đang managed.
        return toResponse(eventRepo.saveAndFlush(event));
    }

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
        if (role == RoleName.STAFF && !permissionService.hasPermission(
                userId, PermissionCode.STAFF_MANAGE_EVENTS)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Nhân viên chưa có quyền quản lý sự kiện");
        }
        return user;
    }

    private MedicalUnit unitOf(User actor) {
        return actor.getRole().getRoleName() == RoleName.MEDICAL
                ? actor.getMedicalUnit() : actor.getEmployee().getMedicalUnit();
    }

    private void validateEventOwnership(DonationEvent event, User actor) {
        if (event.getMedicalUnit() == null
                || !Objects.equals(event.getMedicalUnit().getMedicalUnitId(),
                unitOf(actor).getMedicalUnitId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Bạn không có quyền quản lý sự kiện này");
        }
    }

    private void validateEventRequest(CreateDonationEventRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thiếu dữ liệu tạo sự kiện");
        }
        validateBanner(request.bannerUrl());

        String eventName = request.eventName();
        if (eventName == null || eventName.isBlank()
                || eventName.trim().length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Tên sự kiện phải có từ 1 đến 200 ký tự");
        }

        LocalDateTime start = request.startDateTime();
        LocalDateTime end = request.endDateTime();
        LocalDateTime deadline = request.registrationDeadline();
        LocalDateTime now = LocalDateTime.now(ZONE);
        if (start == null || end == null || !start.isAfter(now) || !end.isAfter(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thời gian diễn ra sự kiện không hợp lệ");
        }
        // Khi chưa có slot, hạn phải trước thời điểm kết thúc sự kiện.
        // Khi có slot, update/create slot kiểm tra hạn trước từng slot.
        if (deadline == null || !deadline.isAfter(now) || !deadline.isBefore(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Hạn đăng ký không hợp lệ");
        }
        if (request.donationType() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Vui lòng chọn loại hiến máu");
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

    private DonationEventResponse toResponse(DonationEvent event) {
        List<EventTimeSlot> slots =
                slotRepo.findByEvent_EventIdOrderByStartAtAsc(
                        event.getEventId()
                );

        return new DonationEventResponse(
                event.getEventId(),
                event.getMedicalUnit().getMedicalUnitId(),
                slots.stream()
                        .map(slot -> slot.getLocation().getLocationId())
                        .distinct()
                        .toList(),
                creatorUserId(event),
                employeeId(event.getCreatedByEmployee()),
                employeeId(event.getReviewedByEmployee()),
                event.getEventName(),
                event.getDescription(),
                event.getBannerUrl(),
                event.getDonationType(),
                event.getStartDateTime(),
                event.getEndDateTime(),
                event.getRegistrationDeadline(),
                slots.stream()
                        .mapToLong(EventTimeSlot::getCapacity)
                        .sum(),
                event.getApprovalStatus(),
                event.getEventStatus(),
                event.getReviewedAt(),
                event.getReviewReason(),
                event.getCreatedAt(),
                event.getUpdatedAt()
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