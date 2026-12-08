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
    import org.springframework.transaction.annotation.Isolation;
    import org.springframework.transaction.annotation.Transactional;
    import org.springframework.web.server.ResponseStatusException;

    import java.time.LocalDateTime;
    import java.time.ZoneId;
    import java.util.*;

    @Service
    @RequiredArgsConstructor
    public class DonationEventApprovalServiceImpl implements DonationEventApprovalService {

        private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

        private final DonationEventRepository eventRepo;
        private final EventTimeSlotRepository slotRepo;
        private final DonationLocationRepository locationRepo;
        private final UserRepository userRepo;
        private final PermissionService permissionService;

        // ADMIN phê duyệt sự kiện
        @Override
        @Transactional(isolation = Isolation.READ_COMMITTED)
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
        @Transactional(isolation = Isolation.READ_COMMITTED)
        public DonationEventResponse rejectEvent(Integer eventId) {
            // Giữ signature Controller cũ; không được từ chối thiếu lý do.
            return rejectEvent(eventId, null);
        }

        @Override
        @Transactional(isolation = Isolation.READ_COMMITTED)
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
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Event ID không hợp lệ");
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

        // Kiểm tra điều kiện trước khi duyệt
        private void validateEventForApproval(DonationEvent event) {
            LocalDateTime now = LocalDateTime.now(VN);

            // 1. Kiểm tra đơn vị tổ chức
            MedicalUnit medicalUnit = event.getMedicalUnit();
            if (medicalUnit == null || !medicalUnit.isOperational()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Đơn vị y tế chưa được phê duyệt");
            }

            if (event.getDonationType() == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Chưa xác định loại hiến máu của sự kiện");
            }

            LocalDateTime start = event.getStartDateTime();
            LocalDateTime end = event.getEndDateTime();
            LocalDateTime deadline = event.getRegistrationDeadline();
            if (start == null || end == null || !start.isAfter(now) || !end.isAfter(start)
                    || deadline == null || !deadline.isAfter(now) || !deadline.isBefore(end)) {
                throw conflict("Thời gian sự kiện hoặc hạn đăng ký không hợp lệ");
            }

            List<EventTimeSlot> slots =
                    slotRepo.findByEvent_EventIdOrderByStartAtAsc(event.getEventId());
            if (slots.isEmpty()) {
                throw conflict("Sự kiện phải có ít nhất một khung giờ");
            }

            SortedSet<Integer> locationIds = new TreeSet<>();
            boolean hasOpenSlot = false;
            for (EventTimeSlot slot : slots) {
                LocalDateTime a = slot.getStartAt();
                LocalDateTime b = slot.getEndAt();
                if (a == null || b == null || !b.isAfter(a)
                        || !a.toLocalDate().equals(b.toLocalDate())
                        || a.isBefore(start) || b.isAfter(end) || !deadline.isBefore(a)) {
                    throw conflict("Thời gian khung giờ hoặc hạn đăng ký không hợp lệ");
                }
                if (slot.getCapacity() == null || slot.getCapacity() <= 0
                        || slot.getLocation() == null
                        || slot.getLocation().getLocationId() == null) {
                    throw conflict("Sức chứa hoặc địa điểm không hợp lệ");
                }
                if (slot.getSlotStatus() == SlotStatus.OPEN) {
                    hasOpenSlot = true;
                } else if (slot.getSlotStatus() != SlotStatus.CLOSED) {
                    throw conflict("Trạng thái khung giờ không hợp lệ");
                }
                locationIds.add(slot.getLocation().getLocationId());
            }
            if (!hasOpenSlot) {
                throw conflict("Sự kiện phải có ít nhất một khung giờ OPEN");
            }

            // Chung thứ tự khóa với EventTimeSlotServiceImpl: event -> location ID tăng dần.
            for (Integer id : locationIds) {
                DonationLocation location = locationRepo.findByIdForUpdate(id)
                        .orElseThrow(() -> conflict("Không tìm thấy địa điểm"));
                if (location.getLocationStatus() != LocationStatus.ACTIVE) {
                    throw conflict("Địa điểm đã ngừng hoạt động");
                }
            }

            // Kiểm tra overlap nội bộ theo từng địa điểm; cho phép song song tại địa điểm khác.
            Map<Integer, LocalDateTime> lastEnd = new HashMap<>();
            for (EventTimeSlot slot : slots) {
                Integer id = slot.getLocation().getLocationId();
                LocalDateTime a = slot.getStartAt();
                LocalDateTime b = slot.getEndAt();
                LocalDateTime previous = lastEnd.put(id, b);
                if (previous != null && a.isBefore(previous)) {
                    throw conflict("Các khung giờ trùng tại cùng địa điểm");
                }

                LocalDateTime day = a.toLocalDate().atStartOfDay();
                for (EventTimeSlot other : slotRepo.findHeldSlots(
                        id, day, day.plusDays(1),
                        List.of(EventApprovalStatus.PENDING, EventApprovalStatus.APPROVED),
                        EventStatus.CANCELLED)) {
                    if (!Objects.equals(event.getEventId(), other.getEvent().getEventId())) {
                        throw conflict("Địa điểm đã được sự kiện khác giữ trong ngày này");
                    }
                }
            }
        }

        private ResponseStatusException conflict(String message) {
            return new ResponseStatusException(HttpStatus.CONFLICT, message);
        }

        // Xác thực ADMIN đang đăng nhập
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

        // Chuyển Entity thành Response DTO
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