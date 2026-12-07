package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.DonationEventResponse;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.DonationEventApprovalService;
import com.example.blooddonation.service.PermissionService;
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

@Service
@RequiredArgsConstructor
public class DonationEventApprovalServiceImpl implements DonationEventApprovalService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final DonationEventRepository eventRepo;
    private final EventTimeSlotRepository slotRepo;
    private final UserRepository userRepo;
    private final PermissionService permissionService;

    // =====================================================================
    // ADMIN: phê duyệt / từ chối
    // =====================================================================

    // ADMIN phê duyệt sự kiện
    @Override
    @Transactional
    public DonationEventResponse approveEvent(Integer eventId) {
        User admin = getCurrentAdmin();
        DonationEvent event = getPendingEventForUpdate(eventId);

        // Kiểm tra sự kiện đủ điều kiện phê duyệt
        validateEventForApproval(event);

        // Phê duyệt và cho phép nhận đăng ký
        event.setApprovalStatus(EventApprovalStatus.APPROVED);
        event.setEventStatus(EventStatus.OPEN);
        event.setReviewedByEmployee(admin.getEmployee());
        event.setReviewedAt(LocalDateTime.now(VN));
        event.setReviewReason(null);

        return toResponse(eventRepo.saveAndFlush(event));
    }

    // ADMIN từ chối sự kiện
    @Override
    @Transactional
    public DonationEventResponse rejectEvent(Integer eventId) {
        // Giữ signature Controller cũ; không được từ chối thiếu lý do.
        return rejectEvent(eventId, null);
    }

    @Override
    @Transactional
    public DonationEventResponse rejectEvent(Integer eventId, String reason) {
        User admin = getCurrentAdmin();

        if (reason == null || reason.isBlank() || reason.trim().length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Lý do từ chối phải có từ 1 đến 2000 ký tự");
        }

        DonationEvent event = getPendingEventForUpdate(eventId);

        event.setApprovalStatus(EventApprovalStatus.REJECTED);
        event.setReviewedByEmployee(admin.getEmployee());
        event.setReviewedAt(LocalDateTime.now(VN));
        event.setReviewReason(reason.trim());

        // EventStatus không có REJECTED.
        // Giữ DRAFT, việc đăng ký sẽ bị chặn bởi approvalStatus.
        event.setEventStatus(EventStatus.DRAFT);

        return toResponse(eventRepo.saveAndFlush(event));
    }

    // Tìm và khóa sự kiện đang chờ phê duyệt
    private DonationEvent getPendingEventForUpdate(Integer eventId) {
        if (eventId == null || eventId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Event ID không hợp lệ");
        }

        DonationEvent event = eventRepo.findByIdForUpdate(eventId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy sự kiện"));

        if (event.getApprovalStatus() != EventApprovalStatus.PENDING
                || event.getEventStatus() != EventStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Sự kiện không ở trạng thái chờ phê duyệt");
        }

        return event;
    }

    // =====================================================================
    // Kiểm tra điều kiện trước khi duyệt
    // =====================================================================

    private void validateEventForApproval(DonationEvent event) {
        LocalDateTime now = LocalDateTime.now(VN);

        // 1. Đơn vị tổ chức
        MedicalUnit medicalUnit = event.getMedicalUnit();
        if (medicalUnit == null || !medicalUnit.isOperational()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đơn vị y tế chưa được phê duyệt");
        }

        // 2. Loại hiến máu
        if (event.getDonationType() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Chưa xác định loại hiến máu của sự kiện");
        }

        // 3. Địa điểm (legacy đến 04.3)
        DonationLocation location = event.getLocation();
        if (location == null || location.getLocationStatus() != LocationStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Địa điểm tổ chức không hợp lệ hoặc đã ngừng hoạt động");
        }

        // 4. Thời gian sự kiện
        LocalDateTime start = event.getStartDateTime();
        LocalDateTime end = event.getEndDateTime();
        if (start == null || end == null
                || !start.isAfter(now)
                || !end.isAfter(start)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Thời gian tổ chức sự kiện không hợp lệ");
        }

        // 5. Thời gian đăng ký
        LocalDateTime open = event.getRegistrationOpenAt();
        LocalDateTime close = event.getRegistrationCloseAt();
        if (open == null || close == null
                || !open.isBefore(close)
                || close.isAfter(start)
                || !close.isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Thời gian đăng ký không hợp lệ hoặc đã kết thúc");
        }

        // 6. Sức chứa sự kiện
        if (event.getCapacity() == null || event.getCapacity() <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Sức chứa sự kiện không hợp lệ");
        }

        // 7. Danh sách khung giờ
        List<EventTimeSlot> slots = slotRepo.findByEvent_EventIdOrderByStartAtAsc(event.getEventId());
        if (slots.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Sự kiện phải có ít nhất một khung giờ");
        }

        // 8. Từng khung giờ
        long totalCapacity = 0;
        boolean hasOpenSlot = false;
        LocalDateTime previousEnd = null;

        for (EventTimeSlot slot : slots) {
            LocalDateTime slotStart = slot.getStartAt();
            LocalDateTime slotEnd = slot.getEndAt();

            if (slotStart == null || slotEnd == null
                    || !slotEnd.isAfter(slotStart)
                    || slotStart.isBefore(start)
                    || slotEnd.isAfter(end)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Có khung giờ nằm ngoài thời gian sự kiện");
            }

            // Không được trùng với khung giờ trước
            if (previousEnd != null && slotStart.isBefore(previousEnd)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Các khung giờ đang bị trùng nhau");
            }
            previousEnd = slotEnd;

            if (slot.getMaxParticipants() == null || slot.getMaxParticipants() <= 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Sức chứa khung giờ không hợp lệ");
            }

            if (slot.getSlotStatus() == SlotStatus.OPEN) {
                hasOpenSlot = true;
            } else if (slot.getSlotStatus() != SlotStatus.CLOSED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Trạng thái khung giờ không hợp lệ");
            }

            // Tính cả CLOSED để việc mở lại không vượt capacity
            totalCapacity += slot.getMaxParticipants();
        }

        // 9. Phải có khung giờ đang mở
        if (!hasOpenSlot) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Sự kiện phải có ít nhất một khung giờ OPEN");
        }

        // 10. Tổng sức chứa khung giờ không vượt sự kiện
        if (totalCapacity > event.getCapacity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Tổng sức chứa khung giờ vượt quá sức chứa sự kiện");
        }
    }

    // =====================================================================
    // Xác thực ADMIN đang đăng nhập
    // =====================================================================

    private User getCurrentAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bạn chưa đăng nhập");
        }

        Integer userId;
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

        if (user.getRole() == null || user.getRole().getRoleName() != RoleName.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Chỉ ADMIN được phê duyệt sự kiện");
        }

        if (user.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(user.getEmailVerified())
                || user.isMustChangePassword()
                || !AccountOperationalPolicy.allows(user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Tài khoản ADMIN không được phép hoạt động");
        }

        if (!permissionService.hasPermission(userId, PermissionCode.ADMIN_REVIEW_EVENTS)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "ADMIN chưa có quyền xét duyệt sự kiện");
        }

        return user;
    }

    // =====================================================================
    // Mapping
    // =====================================================================

    // Chuyển Entity thành Response DTO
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