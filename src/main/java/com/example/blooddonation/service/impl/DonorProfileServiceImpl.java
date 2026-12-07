package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.Citizen;
import com.example.blooddonation.entity.DonorProfile;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.CitizenRepository;
import com.example.blooddonation.repository.DonorProfileRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.service.DonorProfileService;
import com.example.blooddonation.service.DonationCooldownService;
import com.example.blooddonation.service.DonationCooldownPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DonorProfileServiceImpl implements DonorProfileService {
    private static final Set<String> BLOOD_TYPES = Set.of(
            "A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");
    private final DonorProfileRepository donorProfileRepo;
    private final UserRepository userRepo;
    private final CitizenRepository citizenRepo;
    private final DonationCooldownService cooldownService;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DonorProfileResponse createDonorProfile(Integer userId, CreateDonorProfileRequest request) {
        Citizen citizen = requireCitizen(userId, true);
        if (request == null) throw bad("Thiếu dữ liệu hồ sơ");
        if (donorProfileRepo.existsByCitizen_CitizenId(citizen.getCitizenId())) {
            throw new DuplicateResourceException("Người dùng đã có hồ sơ người hiến");
        }
        validateMeasure(request.height(), "Chiều cao");
        validateMeasure(request.weight(), "Cân nặng");
        validateHistory(request.selfReportedLastDonationDate(), request.selfReportedDonationType());
        DonorProfile donor = new DonorProfile();
        donor.setCitizen(citizen);
        donor.setHeight(request.height());
        donor.setWeight(request.weight());
        setSelfReportedBloodType(donor, normalizeBloodType(request.bloodTypeName()));
        donor.setSelfReportedLastDonationDate(request.selfReportedLastDonationDate());
        donor.setSelfReportedDonationType(request.selfReportedDonationType());
        // AVAILABLE là trạng thái nghiệp vụ ban đầu, KHÔNG phải kết luận khám.
        donor.setDonorStatus(DonorStatus.AVAILABLE);
        donor.setAvailableForMatching(Boolean.TRUE.equals(request.isAvailableForMatching()));
        // Chỉ làm mới trạng thái/ngày chính thức; tự khai vẫn tách biệt.
        cooldownService.refreshOfficialStatus(donor);
        return toResponse(donorProfileRepo.saveAndFlush(donor));
    }

    @Override
    @Transactional(readOnly = true)
    public DonorProfileResponse getMyDonorProfile(Integer userId) {
        Citizen citizen = requireCitizen(userId, false);
        DonorProfile donor = loadDonor(citizen.getCitizenId());
        // GET đọc trạng thái mới nhất, không ghi DB trong transaction read-only.
        return toResponse(donor, cooldownService.assess(donor));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DonorProfileResponse updateDonorProfile(Integer userId, UpdateDonorProfileRequest request) {
        Citizen citizen = requireCitizen(userId, true);
        DonorProfile donor = loadDonor(citizen.getCitizenId());
        if (request == null) throw bad("Thiếu dữ liệu cập nhật");
        boolean clearBlood = Boolean.TRUE.equals(request.clearBloodType());
        boolean clearHistory = Boolean.TRUE.equals(request.clearSelfReportedHistory());
        if (request.bloodTypeName() == null && request.height() == null
                && request.weight() == null && request.isAvailableForMatching() == null
                && request.selfReportedLastDonationDate() == null
                && request.selfReportedDonationType() == null && !clearBlood && !clearHistory) {
            throw bad("Không có dữ liệu cần cập nhật");
        }
        if (clearBlood && request.bloodTypeName() != null) throw bad("Không thể vừa nhập vừa xóa nhóm máu");
        if (clearHistory && (request.selfReportedLastDonationDate() != null
                || request.selfReportedDonationType() != null)) throw bad("Không thể vừa nhập vừa xóa lịch sử tự khai");

        if (clearBlood || request.bloodTypeName() != null) {
            String value = clearBlood ? null : normalizeBloodType(request.bloodTypeName());
            if (donor.getBloodTypeSource() == BloodTypeSource.MEDICAL_VERIFIED) {
                if (clearBlood || !Objects.equals(value, donor.getBloodTypeName())) {
                    throw bad("Không được tự sửa hoặc xóa nhóm máu đã xác minh");
                }
            } else if (clearBlood || !Objects.equals(value, donor.getBloodTypeName())) {
                setSelfReportedBloodType(donor, value);
            }
        }
        if (request.height() != null) {
            validateMeasure(request.height(), "Chiều cao");
            donor.setHeight(request.height());
        }
        if (request.weight() != null) {
            validateMeasure(request.weight(), "Cân nặng");
            donor.setWeight(request.weight());
        }
        if (clearHistory) {
            donor.setSelfReportedLastDonationDate(null);
            donor.setSelfReportedDonationType(null);
        } else if (request.selfReportedLastDonationDate() != null || request.selfReportedDonationType() != null) {
            // Cập nhật theo cặp, tránh ghép ngày mới với loại hiến cũ.
            validateHistory(request.selfReportedLastDonationDate(), request.selfReportedDonationType());
            donor.setSelfReportedLastDonationDate(request.selfReportedLastDonationDate());
            donor.setSelfReportedDonationType(request.selfReportedDonationType());
        }
        if (request.isAvailableForMatching() != null) {
            if (request.isAvailableForMatching()) {
                validateMeasure(donor.getHeight(), "Chiều cao");
                validateMeasure(donor.getWeight(), "Cân nặng");
                if (donor.getDonorStatus() == null) throw bad("Hồ sơ cũ đang chờ đối soát lịch sử hiến");
            }
            donor.setAvailableForMatching(request.isAvailableForMatching());
        }
        cooldownService.refreshOfficialStatus(donor);
        return toResponse(donorProfileRepo.saveAndFlush(donor));
    }

    private User requireUser(Integer userId, boolean write) {
        if (userId == null || userId <= 0) throw new AccessDeniedException("Token không hợp lệ");
        // Khóa USER trước để tuần tự hóa tạo/cập nhật của cùng người dùng.
        User user = (write ? userRepo.findByIdForUpdate(userId) : userRepo.findByIdWithRole(userId))
                .orElseThrow(() -> new AccessDeniedException("Tài khoản không hợp lệ"));
        if (user.getRole() == null || user.getRole().getRoleName() != RoleName.USER
                || user.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(user.getEmailVerified()) || user.isMustChangePassword()) {
            throw new AccessDeniedException("Chỉ USER đã kích hoạt được quản lý hồ sơ người hiến");
        }
        return user;
    }

    private Citizen requireCitizen(Integer userId, boolean write) {
        User user = requireUser(userId, write);
        return citizenRepo.findByUser_UserId(user.getUserId())
                .orElseThrow(() -> new IllegalStateException("Tài khoản USER chưa có hồ sơ CITIZEN"));
    }

    private DonorProfile loadDonor(Integer citizenId) {
        return donorProfileRepo.findByCitizen_CitizenId(citizenId)
                .orElseThrow(() -> new ResourceNotFoundException("Bạn chưa đăng ký làm người hiến máu"));
    }

    private String normalizeBloodType(String value) {
        if (value == null) return null;
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!BLOOD_TYPES.contains(normalized)) throw bad("Nhóm máu phải là A+, A-, B+, B-, AB+, AB-, O+, O- hoặc null");
        return normalized;
    }

    private void setSelfReportedBloodType(DonorProfile donor, String value) {
        donor.setBloodTypeName(value);
        donor.setBloodTypeSource(value == null ? BloodTypeSource.UNKNOWN : BloodTypeSource.SELF_REPORTED);
        donor.setBloodTypeUpdatedAt(value == null ? null : LocalDateTime.now());
        // Không ghi vào các cột ABO/Rh legacy: không mở API nghiệp vụ cũ.
    }

    private void validateMeasure(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0 || value.compareTo(new BigDecimal("999.99")) > 0
                || value.stripTrailingZeros().scale() > 2) {
            throw bad(field + " phải dương và phù hợp DECIMAL(5,2)");
        }
    }

    private void validateHistory(LocalDate date, DonationType type) {
        if ((date == null) != (type == null)) throw bad("Ngày hiến và loại hiến tự khai phải đi cùng nhau");
        if (date != null && date.isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")))) {
            throw bad("Ngày hiến tự khai không được ở tương lai");
        }
    }

    private IllegalArgumentException bad(String message) { return new IllegalArgumentException(message); }

    private DonorProfileResponse toResponse(DonorProfile d) {
        return toResponse(d, null);
    }

    private DonorProfileResponse toResponse(DonorProfile d, DonationCooldownPolicy.Assessment assessment) {
        return new DonorProfileResponse(d.getDonorProfileId(), d.getCitizen().getUser().getUserId(),
                d.getBloodTypeName(), d.getBloodTypeSource(), d.getBloodTypeUpdatedAt(),
                d.getHeight(), d.getWeight(), assessment == null ? d.getDonorStatus() : assessment.officialStatus(),
                Boolean.TRUE.equals(d.getAvailableForMatching()),
                d.getSelfReportedLastDonationDate(), d.getSelfReportedDonationType(),
                assessment == null ? d.getLastDonationDate() : assessment.lastDonationDate(),
                assessment == null ? d.getNextEligibleDate() : assessment.nextEligibleDate(), d.getCreatedAt(), d.getUpdatedAt());
    }
}