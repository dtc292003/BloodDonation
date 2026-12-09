package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.DonationEventCatalogResponse;
import com.example.blooddonation.dto.DonationEventCatalogResponse.LocationOption;
import com.example.blooddonation.dto.DonationEventCatalogResponse.SlotOption;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.DonationEventCatalogService;
import com.example.blooddonation.service.PermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DonationEventCatalogServiceImpl implements DonationEventCatalogService {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private final DonationEventRepository eventRepo;
    private final EventTimeSlotRepository slotRepo;
    private final DonationLocationRepository locationRepo;
    private final EventRegistrationRepository registrationRepo;
    private final UserRepository userRepo;
    private final PermissionService permissionService;

    @Override
    public List<DonationEventCatalogResponse> listAvailable() {
        requireRole(currentActor(), RoleName.USER);
        LocalDateTime now = LocalDateTime.now(VN);
        return eventRepo.findByApprovalStatusAndEventStatusOrderByStartDateTimeAscEventIdAsc(
                        EventApprovalStatus.APPROVED, EventStatus.OPEN)
                .stream().map(e -> available(e, now)).flatMap(Optional::stream).toList();
    }

    @Override
    public DonationEventCatalogResponse getAvailable(Integer eventId) {
        requireRole(currentActor(), RoleName.USER);
        if (eventId == null || eventId <= 0) throw error(HttpStatus.BAD_REQUEST, "Event ID không hợp lệ");
        LocalDateTime now = LocalDateTime.now(VN);
        return eventRepo.findById(eventId).flatMap(e -> available(e, now))
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Không tìm thấy sự kiện đang mở đăng ký"));
    }

    @Override
    public List<DonationEventCatalogResponse> listPending() {
        User actor = currentActor();
        requireRole(actor, RoleName.ADMIN);
        requirePermission(actor, PermissionCode.ADMIN_REVIEW_EVENTS);
        return eventRepo.findByApprovalStatusAndEventStatusOrderByStartDateTimeAscEventIdAsc(
                        EventApprovalStatus.PENDING, EventStatus.DRAFT)
                .stream().map(e -> response(e, slotRepo.findByEvent_EventIdOrderByStartAtAsc(e.getEventId())
                        .stream().map(this::slotOption).toList())).toList();
    }

    @Override
    public List<LocationOption> listLocations() {
        User actor = currentActor();
        RoleName role = actor.getRole().getRoleName();
        if (role == RoleName.STAFF) requirePermission(actor, PermissionCode.STAFF_MANAGE_EVENTS);
        else requireRole(actor, RoleName.MEDICAL);
        return locationRepo.findAll().stream()
                .filter(l -> l.getLocationStatus() == LocationStatus.ACTIVE)
                .sorted(Comparator.comparing(DonationLocation::getLocationName)
                        .thenComparing(DonationLocation::getLocationId))
                .map(l -> new LocationOption(l.getLocationId(), l.getLocationName(), l.getAddress()))
                .toList();
    }

    private Optional<DonationEventCatalogResponse> available(DonationEvent e, LocalDateTime now) {
        if (e.getApprovalStatus() != EventApprovalStatus.APPROVED || e.getEventStatus() != EventStatus.OPEN
                || e.getMedicalUnit() == null || !e.getMedicalUnit().isOperational()
                || e.getStartDateTime() == null || e.getEndDateTime() == null
                || !e.getEndDateTime().isAfter(e.getStartDateTime()) || !now.isBefore(e.getEndDateTime())
                || e.getRegistrationDeadline() == null || !now.isBefore(e.getRegistrationDeadline())) {
            return Optional.empty();
        }
        List<SlotOption> slots = slotRepo.findByEvent_EventIdOrderByStartAtAsc(e.getEventId()).stream()
                .filter(s -> s.getSlotStatus() == SlotStatus.OPEN && s.getLocation() != null
                        && s.getLocation().getLocationStatus() == LocationStatus.ACTIVE
                        && s.getStartAt() != null && s.getEndAt() != null
                        && s.getEndAt().isAfter(s.getStartAt()) && now.isBefore(s.getStartAt())
                        && !s.getStartAt().isBefore(e.getStartDateTime())
                        && !s.getEndAt().isAfter(e.getEndDateTime())
                        && s.getCapacity() != null && s.getCapacity() > 0)
                .map(this::slotOption).toList();
        return slots.isEmpty() ? Optional.empty() : Optional.of(response(e, slots));
    }

    private SlotOption slotOption(EventTimeSlot s) {
        DonationLocation l = s.getLocation();
        long occupied = registrationRepo.countBySlot_SlotIdAndRegistrationStatusIn(
                s.getSlotId(), EventRegistrationStatus.OCCUPYING_STATUSES);
        return new SlotOption(s.getSlotId(), l.getLocationId(), l.getLocationName(), l.getAddress(),
                s.getStartAt(), s.getEndAt(), s.getCapacity(),
                Math.max(0L, (long) s.getCapacity() - occupied), s.getSlotStatus());
    }

    private DonationEventCatalogResponse response(DonationEvent e, List<SlotOption> slots) {
        return new DonationEventCatalogResponse(e.getEventId(), e.getMedicalUnit().getMedicalUnitId(),
                e.getMedicalUnit().getMedicalUnitName(), e.getEventName(), e.getDescription(),
                e.getBannerUrl(), e.getDonationType(), e.getStartDateTime(), e.getEndDateTime(),
                e.getRegistrationDeadline(), e.getApprovalStatus(), e.getEventStatus(), slots);
    }

    private User currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken jwt) || !auth.isAuthenticated())
            throw error(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập");
        int id;
        try {
            id = Integer.parseInt(jwt.getToken().getSubject());
            if (id <= 0 || !Integer.toString(id).equals(jwt.getToken().getSubject()))
                throw new NumberFormatException();
        } catch (NumberFormatException ex) {
            throw error(HttpStatus.UNAUTHORIZED, "Token không hợp lệ");
        }
        User actor = userRepo.findByIdWithRole(id)
                .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản"));
        if (actor.getUserStatus() != UserStatus.ACTIVE || !Boolean.TRUE.equals(actor.getEmailVerified())
                || actor.isMustChangePassword() || !AccountOperationalPolicy.allows(actor))
            throw error(HttpStatus.FORBIDDEN, "Tài khoản chưa đủ điều kiện hoạt động");
        return actor;
    }

    private void requireRole(User actor, RoleName role) {
        if (actor.getRole().getRoleName() != role) throw error(HttpStatus.FORBIDDEN, "Không có quyền truy cập");
    }

    private void requirePermission(User actor, PermissionCode code) {
        if (!permissionService.hasPermission(actor.getUserId(), code))
            throw error(HttpStatus.FORBIDDEN, "Không có quyền thực hiện nghiệp vụ");
    }

    private ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}