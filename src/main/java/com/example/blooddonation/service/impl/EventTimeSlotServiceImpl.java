package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.EventTimeSlotService;
import com.example.blooddonation.service.PermissionService;
import jakarta.persistence.EntityManager;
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
public class EventTimeSlotServiceImpl implements EventTimeSlotService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final List<EventApprovalStatus> HOLDING = List.of(
            EventApprovalStatus.PENDING, EventApprovalStatus.APPROVED);

    private final EventTimeSlotRepository slotRepo;
    private final DonationEventRepository eventRepo;
    private final UserRepository userRepo;
    private final EventRegistrationRepository registrationRepo;
    private final EntityManager entityManager;
    private final DonationLocationRepository locationRepo;
    private final PermissionService permissionService;

    // =====================================================================
    // Tạo khung giờ
    // =====================================================================

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventTimeSlotResponse createSlot(CreateEventTimeSlotRequest request) {
        User actor = getCurrentEventManager();

        if (request == null) {
            throw bad("Thiếu thông tin khung giờ");
        }
        validateId(request.eventId(), "Event ID");
        validateId(request.locationId(), "Location ID");

        // Khóa event trước, rồi mới khóa địa điểm
        DonationEvent event = lockEvent(request.eventId());
        validateEventOwnership(event, actor);
        requireEditable(event);
        validateSlot(event, request.startAt(), request.endAt(), request.capacity());

        DonationLocation location = lockLocation(request.locationId());
        requireActive(location);
        validateReservation(event, location, request.startAt(), request.endAt(), null);
        validateLegacyLimit(event, request.startAt(), request.endAt(), request.capacity(), null);

        EventTimeSlot slot = new EventTimeSlot();
        slot.setEvent(event);
        slot.setLocation(location);
        slot.setStartAt(request.startAt());
        slot.setEndAt(request.endAt());
        slot.setCapacity(request.capacity());
        slot.setSlotStatus(SlotStatus.OPEN);

        return toResponse(slotRepo.save(slot));
    }

    // =====================================================================
    // Xem khung giờ
    // =====================================================================

    @Override
    @Transactional(readOnly = true)
    public List<EventTimeSlotResponse> getSlotsByEvent(Integer eventId) {
        User actor = getCurrentEventManager();
        validateId(eventId, "Event ID");

        DonationEvent event = eventRepo.findById(eventId)
                .orElseThrow(() -> notFound("Không tìm thấy sự kiện"));
        validateEventOwnership(event, actor);

        return slotRepo.findByEvent_EventIdOrderByStartAtAsc(eventId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // =====================================================================
    // Cập nhật khung giờ
    // =====================================================================

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventTimeSlotResponse updateSlot(Integer slotId, UpdateEventTimeSlotRequest request) {
        User actor = getCurrentEventManager();
        validateId(slotId, "Slot ID");

        if (request == null
                || (request.locationId() == null
                && request.startAt() == null
                && request.endAt() == null
                && request.capacity() == null)) {
            throw bad("Vui lòng nhập ít nhất một thông tin cần cập nhật");
        }

        EventTimeSlot slot = getSlot(slotId);
        DonationEvent event = lockEvent(slot.getEvent().getEventId());
        entityManager.refresh(slot);
        validateEventOwnership(event, actor);
        requireEditable(event);

        // --- Gộp giá trị mới với giá trị hiện có ---
        Integer oldLocationId = slot.getLocation().getLocationId();
        Integer newLocationId = request.locationId() == null ? oldLocationId : request.locationId();
        validateId(newLocationId, "Location ID");

        LocalDateTime start = request.startAt() == null ? slot.getStartAt() : request.startAt();
        LocalDateTime end = request.endAt() == null ? slot.getEndAt() : request.endAt();
        Integer capacity = request.capacity() == null ? slot.getCapacity() : request.capacity();

        validateSlot(event, start, end, capacity);

        // --- Không cho đổi khi đã có người đăng ký ---
        boolean changed = !Objects.equals(oldLocationId, newLocationId)
                || !Objects.equals(start, slot.getStartAt())
                || !Objects.equals(end, slot.getEndAt())
                || !Objects.equals(capacity, slot.getCapacity());

        if (changed && registrationRepo.countBySlot_SlotIdAndRegistrationStatus(
                slotId, EventRegistrationStatus.REGISTERED) > 0) {
            throw conflict("Khung giờ đã có người đăng ký");
        }

        // --- Khóa địa điểm ---
        // Khóa event trước, sau đó khóa các LocationID tăng dần để giảm deadlock.
        Map<Integer, DonationLocation> locked = new HashMap<>();
        for (Integer id : new TreeSet<>(List.of(oldLocationId, newLocationId))) {
            locked.put(id, lockLocation(id));
        }
        DonationLocation location = locked.get(newLocationId);
        requireActive(location);

        validateReservation(event, location, start, end, slotId);
        validateLegacyLimit(event, start, end, capacity, slotId);

        // --- Ghi vào entity ---
        slot.setLocation(location);
        slot.setStartAt(start);
        slot.setEndAt(end);
        slot.setCapacity(capacity);

        return toResponse(slotRepo.save(slot));
    }

    // =====================================================================
    // Đóng / mở khung giờ
    // =====================================================================

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventTimeSlotResponse closeSlot(Integer slotId) {
        return changeSlotStatus(slotId, SlotStatus.CLOSED);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventTimeSlotResponse openSlot(Integer slotId) {
        return changeSlotStatus(slotId, SlotStatus.OPEN);
    }

    private EventTimeSlotResponse changeSlotStatus(Integer slotId, SlotStatus target) {
        User actor = getCurrentEventManager();
        validateId(slotId, "Slot ID");

        EventTimeSlot slot = getSlot(slotId);
        DonationEvent event = lockEvent(slot.getEvent().getEventId());
        entityManager.refresh(slot);
        validateEventOwnership(event, actor);

        if (event.getEventStatus() == EventStatus.COMPLETED
                || event.getEventStatus() == EventStatus.CANCELLED
                || event.getApprovalStatus() == EventApprovalStatus.REJECTED) {
            throw conflict("Không thể thay đổi khung giờ của sự kiện này");
        }
        if (!slot.getStartAt().isAfter(LocalDateTime.now(VN))) {
            throw conflict("Khung giờ đã bắt đầu hoặc kết thúc");
        }
        if (slot.getSlotStatus() == target) {
            throw conflict("Khung giờ đã ở trạng thái " + target);
        }

        // Mở lại phải kiểm tra lại địa điểm và chồng lấn
        if (target == SlotStatus.OPEN) {
            DonationLocation location = lockLocation(slot.getLocation().getLocationId());
            requireActive(location);
            validateReservation(event, location, slot.getStartAt(), slot.getEndAt(), slotId);
        }

        // CLOSED chỉ đóng đăng ký, không giải phóng lịch địa điểm.
        slot.setSlotStatus(target);

        return toResponse(slotRepo.save(slot));
    }

    // =====================================================================
    // Validate
    // =====================================================================

    private void requireEditable(DonationEvent event) {
        if (event.getApprovalStatus() != EventApprovalStatus.PENDING
                || event.getEventStatus() != EventStatus.DRAFT
                || event.getStartDateTime() == null
                || !event.getStartDateTime().isAfter(LocalDateTime.now(VN))) {
            throw conflict("Chỉ được thay đổi khung giờ sự kiện đang chờ duyệt và chưa bắt đầu");
        }
    }

    private void validateSlot(DonationEvent event, LocalDateTime start, LocalDateTime end, Integer capacity) {
        if (start == null
                || end == null
                || !start.isAfter(LocalDateTime.now(VN))
                || !end.isAfter(start)
                || !start.toLocalDate().equals(end.toLocalDate())) {
            throw bad("Khung giờ phải ở tương lai, cùng ngày và giờ kết thúc sau giờ bắt đầu");
        }
        if (event.getStartDateTime() == null
                || event.getEndDateTime() == null
                || start.isBefore(event.getStartDateTime())
                || end.isAfter(event.getEndDateTime())) {
            throw bad("Khung giờ phải nằm trong thời gian sự kiện");
        }
        if (capacity == null || capacity <= 0) {
            throw bad("Sức chứa phải lớn hơn 0");
        }
        if (event.getRegistrationCloseAt() == null
                || !event.getRegistrationCloseAt().isBefore(start)) {
            throw bad("Hạn đăng ký phải trước giờ bắt đầu khung giờ");
        }
    }

    private void validateReservation(DonationEvent event, DonationLocation location,
                                     LocalDateTime start, LocalDateTime end, Integer excludedId) {
        LocalDateTime dayStart = start.toLocalDate().atStartOfDay();

        for (EventTimeSlot other : slotRepo.findHeldSlots(
                location.getLocationId(), dayStart, dayStart.plusDays(1), HOLDING, EventStatus.CANCELLED)) {

            if (excludedId != null && excludedId.equals(other.getSlotId())) {
                continue;
            }
            if (!Objects.equals(event.getEventId(), other.getEvent().getEventId())) {
                throw conflict("Địa điểm đã được sự kiện khác giữ trong ngày này");
            }
            if (overlaps(start, end, other)) {
                throw conflict("Khung giờ trùng tại địa điểm này");
            }
        }
    }

    // Chỉ 04.3A: giữ hai giới hạn cũ để tương thích Approval/Event hiện tại.
    // 04.3B bỏ toàn bộ helper này cùng event.capacity và overlap toàn sự kiện.
    private void validateLegacyLimit(DonationEvent event, LocalDateTime start, LocalDateTime end,
                                     Integer capacity, Integer excludedId) {
        long total = capacity;

        for (EventTimeSlot other : slotRepo.findByEvent_EventIdOrderByStartAtAsc(event.getEventId())) {
            if (excludedId != null && excludedId.equals(other.getSlotId())) {
                continue;
            }
            if (overlaps(start, end, other)) {
                throw conflict("Khung giờ trùng trong sự kiện (giới hạn chuyển tiếp)");
            }
            total += other.getCapacity();
        }

        if (event.getCapacity() == null || total > event.getCapacity()) {
            throw conflict("Tổng sức chứa vượt giới hạn sự kiện (giới hạn chuyển tiếp)");
        }
    }

    private boolean overlaps(LocalDateTime start, LocalDateTime end, EventTimeSlot other) {
        return start.isBefore(other.getEndAt()) && end.isAfter(other.getStartAt());
    }

    private void requireActive(DonationLocation location) {
        if (location.getLocationStatus() != LocationStatus.ACTIVE) {
            throw bad("Địa điểm đã ngừng hoạt động");
        }
    }

    private void validateId(Integer id, String name) {
        if (id == null || id <= 0) {
            throw bad(name + " không hợp lệ");
        }
    }

    // =====================================================================
    // Loaders
    // =====================================================================

    private DonationEvent lockEvent(Integer id) {
        return eventRepo.findByIdForUpdate(id)
                .orElseThrow(() -> notFound("Không tìm thấy sự kiện"));
    }

    private EventTimeSlot getSlot(Integer id) {
        return slotRepo.findById(id)
                .orElseThrow(() -> notFound("Không tìm thấy khung giờ"));
    }

    private DonationLocation lockLocation(Integer id) {
        return locationRepo.findByIdForUpdate(id)
                .orElseThrow(() -> notFound("Không tìm thấy địa điểm"));
    }

    // =====================================================================
    // Exception helpers
    // =====================================================================

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    // =====================================================================
    // Mapping
    // =====================================================================

    private EventTimeSlotResponse toResponse(EventTimeSlot slot) {
        DonationLocation location = slot.getLocation();
        return new EventTimeSlotResponse(
                slot.getSlotId(),
                slot.getEvent().getEventId(),
                location.getLocationId(),
                location.getLocationName(),
                location.getAddress(),
                slot.getStartAt(),
                slot.getEndAt(),
                slot.getCapacity(),
                slot.getSlotStatus(),
                slot.getCreatedAt()
        );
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
}