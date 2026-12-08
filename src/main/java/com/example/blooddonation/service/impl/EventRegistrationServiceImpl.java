package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.CheckInRequest;
import com.example.blooddonation.dto.CreateEventRegistrationRequest;
import com.example.blooddonation.dto.EventRegistrationResponse;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.DonationCooldownService;
import com.example.blooddonation.service.EventRegistrationService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EventRegistrationServiceImpl implements EventRegistrationService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final EventRegistrationRepository registrationRepo;
    private final DonationEventRepository eventRepo;
    private final EventTimeSlotRepository slotRepo;
    private final DonorProfileRepository donorRepo;
    private final CitizenRepository citizenRepo;
    private final HealthProfileRepository healthRepo;
    private final UserRepository userRepo;
    private final DonationCooldownService cooldownService;
    private final EntityManager entityManager;

    // =====================================================================
    // USER: đăng ký tham gia sự kiện
    // =====================================================================

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventRegistrationResponse register(CreateEventRegistrationRequest request) {

        // 1. Kiểm tra dữ liệu đầu vào
        if (request == null
                || request.eventId() == null
                || request.slotId() == null
                || request.eventId() <= 0
                || request.slotId() <= 0) {
            throw error(HttpStatus.BAD_REQUEST, "Thông tin sự kiện hoặc khung giờ không hợp lệ");
        }

        User user = getCurrentUser();
        LocalDateTime now = LocalDateTime.now(VN);

        // 2. Khóa sự kiện trong transaction để bảo vệ sức chứa
        DonationEvent event = eventRepo.findByIdForUpdate(request.eventId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sự kiện hiến máu"));
        validateEvent(event, now);

        // 3. Tìm khung giờ thuộc đúng sự kiện
        EventTimeSlot slot = slotRepo.findBySlotIdAndEvent_EventId(request.slotId(), event.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khung giờ thuộc sự kiện"));
        validateSlot(slot, event, now);

        // 4. Tìm hồ sơ CITIZEN của tài khoản đang đăng nhập
        Citizen citizen = citizenRepo.findByUser_UserId(user.getUserId())
                .orElseThrow(() -> new IllegalStateException("Tài khoản USER chưa có hồ sơ CITIZEN"));

        // 5. Hồ sơ người hiến
        DonorProfile donor = donorRepo.findByCitizen_CitizenId(citizen.getCitizenId())
                .orElseThrow(() -> error(HttpStatus.CONFLICT, "Vui lòng tạo hồ sơ người hiến trước khi đăng ký"));

        // 6. Hồ sơ sức khỏe
        HealthProfile health = healthRepo.findByDonorProfile_DonorProfileId(donor.getDonorProfileId())
                .orElseThrow(() -> error(HttpStatus.CONFLICT, "Vui lòng hoàn thành hồ sơ sức khỏe"));

        if (health.getHeightCm() == null
                || health.getWeightKg() == null
                || health.getHeightCm().signum() <= 0
                || health.getWeightKg().signum() <= 0) {
            throw error(HttpStatus.CONFLICT, "Hồ sơ sức khỏe chưa đầy đủ");
        }

        // 7. Kiểm tra tuổi tại ngày dự kiến hiến
        if (user.getDateOfBirth() == null) {
            throw error(HttpStatus.CONFLICT, "Vui lòng cập nhật ngày sinh");
        }

        int age = Period.between(user.getDateOfBirth(), slot.getStartAt().toLocalDate()).getYears();
        if (age < 18 || age > 60) {
            throw error(HttpStatus.CONFLICT, "Độ tuổi chưa đáp ứng điều kiện đăng ký hiến máu");
        }

        // 8. Kiểm tra khoảng nghỉ giữa các lần hiến
        var cooldown = cooldownService.checkCooldown(donor.getDonorProfileId());

        if (cooldown.requiresMedicalReview()) {
            throw error(HttpStatus.CONFLICT, "Lịch sử hiến máu cần nhân viên y tế kiểm tra");
        }

        // So sánh với thời điểm diễn ra khung giờ, không chỉ với thời điểm đăng ký
        if (cooldown.nextAllowedAt() != null
                && slot.getStartAt().isBefore(cooldown.nextAllowedAt())) {
            throw error(HttpStatus.CONFLICT, "Chưa đủ khoảng nghỉ hiến máu tại ngày tham gia");
        }

        // 9. Kiểm tra đăng ký đã tồn tại
        Optional<EventRegistration> existing = registrationRepo
                .findByEvent_EventIdAndDonorProfile_DonorProfileId(
                        event.getEventId(), donor.getDonorProfileId());

        if (existing.isPresent()) {
            EventRegistration old = existing.get();

            if (old.getRegistrationStatus() != EventRegistrationStatus.CANCELLED) {
                throw new DuplicateResourceException("Bạn đã có đăng ký trong sự kiện này");
            }
            if (old.getCheckInStatus() == CheckInStatus.CHECKED_IN) {
                throw error(HttpStatus.CONFLICT, "Không thể đăng ký lại lượt đã điểm danh");
            }
        }

        // 10. Kiểm tra sức chứa khung giờ
        long slotCount = registrationRepo.countBySlot_SlotIdAndRegistrationStatus(
                slot.getSlotId(), EventRegistrationStatus.REGISTERED);

        if (slot.getCapacity() == null
                || slot.getCapacity() <= 0
                || slotCount >= slot.getCapacity()) {
            throw error(HttpStatus.CONFLICT, "Khung giờ đã hết chỗ");
        }

        // 11. Tạo mới, hoặc tái sử dụng bản ghi cũ nếu từng hủy
        EventRegistration registration = existing.orElseGet(EventRegistration::new);

        registration.setEvent(event);
        registration.setSlot(slot);
        registration.setDonorProfile(donor);
        registration.setRegistrationStatus(EventRegistrationStatus.REGISTERED);
        registration.setCheckInStatus(CheckInStatus.NOT_CHECKED_IN);
        registration.setQrCodeToken(UUID.randomUUID().toString());
        registration.setRegisteredAt(now);
        registration.setCheckedInAt(null);
        registration.setCheckedInByUser(null);
        registration.setCancelledAt(null);

        return toResponse(registrationRepo.saveAndFlush(registration));
    }

    // =====================================================================
    // USER: hủy đăng ký
    // =====================================================================

    @Override
    @Transactional
    public EventRegistrationResponse cancelRegistration(Integer registrationId) {
        User user = getCurrentUser();

        EventRegistration registration = registrationRepo.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đăng ký sự kiện"));

        // Kiểm tra quyền sở hữu
        if (!registration.getDonorProfile().getCitizen().getUser().getUserId()
                .equals(user.getUserId())) {
            throw error(HttpStatus.FORBIDDEN, "Bạn không có quyền hủy đăng ký này");
        }

        // Chỉ hủy được đăng ký đang hiệu lực
        if (registration.getRegistrationStatus() != EventRegistrationStatus.REGISTERED) {
            throw error(HttpStatus.CONFLICT, "Đăng ký không ở trạng thái có thể hủy");
        }

        // Không cho hủy khi đã check-in
        if (registration.getCheckInStatus() == CheckInStatus.CHECKED_IN) {
            throw error(HttpStatus.CONFLICT, "Không thể hủy đăng ký đã điểm danh");
        }

        // Không cho hủy khi khung giờ đã bắt đầu
        LocalDateTime now = LocalDateTime.now(VN);
        if (!now.isBefore(registration.getSlot().getStartAt())) {
            throw error(HttpStatus.CONFLICT, "Đã quá thời gian cho phép hủy đăng ký");
        }

        registration.setRegistrationStatus(EventRegistrationStatus.CANCELLED);
        registration.setCancelledAt(now);

        // Vô hiệu hóa QR cũ bằng cách đổi token
        registration.setQrCodeToken(UUID.randomUUID().toString());

        return toResponse(registrationRepo.saveAndFlush(registration));
    }

    // =====================================================================
    // USER: xem danh sách đăng ký của mình
    // =====================================================================

    @Override
    @Transactional(readOnly = true)
    public List<EventRegistrationResponse> getMyRegistrations() {
        User user = getCurrentUser();

        return registrationRepo
                .findByDonorProfile_Citizen_User_UserIdOrderByRegisteredAtDesc(user.getUserId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // =====================================================================
    // MEDICAL: check-in người tham gia bằng QR
    // =====================================================================

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventRegistrationResponse checkIn(CheckInRequest request) {

        // 1. Xác thực nhân viên y tế
        User medicalUser = getCurrentMedicalForCheckIn();

        if (request == null
                || request.qrCodeToken() == null
                || request.qrCodeToken().isBlank()) {
            throw error(HttpStatus.BAD_REQUEST, "Mã QR không hợp lệ");
        }

        String token = request.qrCodeToken().trim();

        // 2. Tìm lượt đăng ký theo QR
        EventRegistration registration = registrationRepo.findByQrCodeToken(token)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Không tìm thấy lượt đăng ký từ mã QR"));

        // 3. Khóa sự kiện để tránh xử lý đồng thời
        DonationEvent event = eventRepo.findByIdForUpdate(registration.getEvent().getEventId())
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Không tìm thấy sự kiện"));

        // Đọc lại lượt đăng ký sau khi khóa sự kiện
        entityManager.refresh(registration);

        // Token có thể đã bị đổi khi USER hủy đăng ký
        if (!token.equals(registration.getQrCodeToken())) {
            throw error(HttpStatus.NOT_FOUND, "Mã QR không còn hợp lệ");
        }

        // 4. Kiểm tra quyền theo đơn vị y tế
        if (medicalUser.getMedicalUnit() == null
                || event.getMedicalUnit() == null
                || !medicalUser.getMedicalUnit().getMedicalUnitId()
                .equals(event.getMedicalUnit().getMedicalUnitId())) {
            throw error(HttpStatus.FORBIDDEN, "Bạn không có quyền check-in sự kiện này");
        }

        // 5. Kiểm tra trạng thái sự kiện
        if (event.getApprovalStatus() != EventApprovalStatus.APPROVED
                || (event.getEventStatus() != EventStatus.OPEN
                && event.getEventStatus() != EventStatus.IN_PROGRESS)) {
            throw error(HttpStatus.CONFLICT, "Sự kiện không cho phép check-in");
        }

        // 6. Kiểm tra trạng thái đăng ký
        if (registration.getRegistrationStatus() != EventRegistrationStatus.REGISTERED) {
            throw error(HttpStatus.CONFLICT, "Lượt đăng ký không còn hiệu lực");
        }

        // 7. Không cho check-in hai lần
        if (registration.getCheckInStatus() == CheckInStatus.CHECKED_IN) {
            throw error(HttpStatus.CONFLICT, "Người tham gia đã được check-in");
        }

        // 8. Kiểm tra thời gian check-in
        EventTimeSlot slot = registration.getSlot();

        if (slot == null || slot.getStartAt() == null || slot.getEndAt() == null) {
            throw error(HttpStatus.CONFLICT, "Khung giờ không hợp lệ");
        }

        LocalDateTime now = LocalDateTime.now(VN);

        // Cho phép check-in từ 30 phút trước khung giờ đến trước khi khung giờ kết thúc
        LocalDateTime earliestCheckIn = slot.getStartAt().minusMinutes(30);

        if (now.isBefore(earliestCheckIn) || !now.isBefore(slot.getEndAt())) {
            throw error(HttpStatus.CONFLICT, "Chưa đến hoặc đã quá thời gian check-in");
        }

        // 9. Ghi nhận check-in
        registration.setCheckInStatus(CheckInStatus.CHECKED_IN);
        registration.setCheckedInAt(now);
        registration.setCheckedInByUser(medicalUser);

        return toResponse(registrationRepo.saveAndFlush(registration));
    }

    // =====================================================================
    // Validate sự kiện / khung giờ
    // =====================================================================

    private void validateEvent(DonationEvent event, LocalDateTime now) {
        if (event.getApprovalStatus() != EventApprovalStatus.APPROVED
                || event.getEventStatus() != EventStatus.OPEN) {
            throw error(HttpStatus.CONFLICT, "Sự kiện chưa được phép nhận đăng ký");
        }

        if (event.getStartDateTime() == null
                || event.getEndDateTime() == null
                || !event.getEndDateTime().isAfter(event.getStartDateTime())
                || !now.isBefore(event.getEndDateTime())) {
            throw error(HttpStatus.CONFLICT, "Sự kiện không còn thời gian đăng ký hợp lệ");
        }

        if (event.getRegistrationDeadline() == null
                || !now.isBefore(event.getRegistrationDeadline())) {
            throw error(HttpStatus.CONFLICT, "Sự kiện đã đóng đăng ký");
        }
    }

    private void validateSlot(EventTimeSlot slot, DonationEvent event, LocalDateTime now) {
        if (slot.getSlotStatus() != SlotStatus.OPEN) {
            throw error(HttpStatus.CONFLICT, "Khung giờ không nhận đăng ký");
        }

        if (slot.getStartAt() == null
                || slot.getEndAt() == null
                || !slot.getEndAt().isAfter(slot.getStartAt())
                || !now.isBefore(slot.getStartAt())
                || slot.getStartAt().isBefore(event.getStartDateTime())
                || slot.getEndAt().isAfter(event.getEndDateTime())) {
            throw error(HttpStatus.CONFLICT, "Thời gian khung giờ không hợp lệ");
        }
    }

    // =====================================================================
    // Lấy người dùng đang đăng nhập
    // =====================================================================

    /** Đọc userId từ JWT của request hiện tại. */
    private Integer getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (!(auth instanceof JwtAuthenticationToken jwtAuth)) {
            throw error(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập");
        }

        try {
            return Integer.valueOf(jwtAuth.getToken().getSubject());
        } catch (NumberFormatException ex) {
            throw error(HttpStatus.UNAUTHORIZED, "Token không hợp lệ");
        }
    }

    /** USER đang hoạt động, dùng cho đăng ký / hủy / xem lịch sử. */
    private User getCurrentUser() {
        Integer userId = getCurrentUserId();

        User user = userRepo.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));

        if (user.getRole() == null || user.getRole().getRoleName() != RoleName.USER) {
            throw error(HttpStatus.FORBIDDEN, "Chỉ USER được đăng ký sự kiện hiến máu");
        }

        if (user.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(user.getEmailVerified())) {
            throw error(HttpStatus.FORBIDDEN, "Tài khoản chưa đủ điều kiện hoạt động");
        }

        return user;
    }

    /** MEDICAL đang hoạt động và thuộc đơn vị y tế đã duyệt, dùng cho check-in. */
    private User getCurrentMedicalForCheckIn() {
        Integer userId = getCurrentUserId();

        User user = userRepo.findByIdWithRole(userId)
                .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản"));

        if (user.getRole() == null || user.getRole().getRoleName() != RoleName.MEDICAL) {
            throw error(HttpStatus.FORBIDDEN, "Chỉ MEDICAL được check-in người hiến");
        }

        if (user.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(user.getEmailVerified())
                || user.getMedicalUnit() == null
                || user.getMedicalUnit().getApprovalStatus() != ApprovalStatus.APPROVED) {
            throw error(HttpStatus.FORBIDDEN, "Tài khoản MEDICAL chưa đủ điều kiện hoạt động");
        }

        return user;
    }

    // =====================================================================
    // Mapper
    // =====================================================================

    private EventRegistrationResponse toResponse(EventRegistration registration) {
        return new EventRegistrationResponse(
                registration.getRegistrationId(),
                registration.getDonorProfile().getCitizen().getUser().getUserId(),
                registration.getEvent().getEventId(),
                registration.getEvent().getEventName(),
                registration.getSlot().getSlotId(),
                registration.getSlot().getStartAt(),
                registration.getSlot().getEndAt(),
                registration.getRegistrationStatus(),
                registration.getCheckInStatus(),
                registration.getQrCodeToken(),
                registration.getRegisteredAt(),
                registration.getCheckedInAt(),
                registration.getCancelledAt(),
                registration.getUpdatedAt(),
                registration.getDonorProfile().getDonorProfileId(),
                registration.getCreatedAt(),
                registration.getNotes()
        );
    }

    private ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

}