package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.NotificationWriter;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.MedicalUnitService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class MedicalUnitServiceImpl implements MedicalUnitService {

    private final MedicalUnitRepository medicalUnitRepo;
    private final NotificationWriter notifications;
    private final EmployeeRepository employeeRepo;
    private final UserRepository userRepo;
    private final RefreshTokenRepository refreshTokenRepo;
    private final EntityManager entityManager;

    @Override
    @Transactional(readOnly = true)
    public List<MedicalUnitResponse> getPendingUnits() {
        return medicalUnitRepo
                .findReadyForReview(
                        ApprovalStatus.PENDING,
                        UserStatus.PENDING_APPROVAL,
                        RoleName.MEDICAL)
                .stream()
                .map(MedicalUnitResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public MedicalUnitResponse getById(Integer id) {
        return MedicalUnitResponse.from(findUnit(id));
    }

    @Override
    @Transactional
    public MedicalUnitResponse reviewUnit(
            Integer medicalUnitId,
            Integer adminId,
            MedicalUnitApprovalRequest request) {

        // ---------- 1. Validate đầu vào ----------
        if (request == null
                || request.decision() == null
                || request.reason() == null
                || request.reason().isBlank()) {
            throw new IllegalArgumentException("Cần hành động và lý do xử lý");
        }

        Employee reviewer = requireReviewer(adminId);

        Integer ownerId = medicalUnitRepo.findOwnerId(medicalUnitId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Không tìm thấy đơn vị y tế"));

        // ---------- 2. Khóa các tài khoản liên quan ----------
        // USER trước MEDICAL_UNIT và refresh_token; giữ thứ tự UserID tăng dần.
        // Module quản lý nhân sự phải phối hợp cùng quy ước khi thêm/chuyển STAFF.
        Set<Integer> ids = new TreeSet<>(
                employeeRepo.findUserIdsByMedicalUnitId(medicalUnitId));
        ids.add(ownerId);

        Map<Integer, User> accounts = new LinkedHashMap<>();
        for (Integer id : ids) {
            accounts.put(id, userRepo.findByIdForUpdate(id)
                    .orElseThrow(() -> conflict("Thiếu tài khoản liên kết")));
        }

        // ---------- 3. Khóa và kiểm tra đơn vị y tế ----------
        MedicalUnit unit = findUnit(medicalUnitId);
        // Đọc lại bản ghi hiện hành dưới khóa, kể cả inverse đã được load trước đó.
        entityManager.refresh(unit, LockModeType.PESSIMISTIC_WRITE);

        if (!ownerId.equals(unit.getUser().getUserId())) {
            throw conflict("Liên kết tài khoản đã thay đổi");
        }

        User owner = accounts.get(ownerId);
        if (owner.getRole() == null
                || owner.getRole().getRoleName() != RoleName.MEDICAL) {
            throw conflict("Tài khoản sở hữu không có Role MEDICAL");
        }

        for (User member : accounts.values()) {
            boolean isOwner = ownerId.equals(member.getUserId());
            boolean isNotStaff = member.getRole() == null
                    || member.getRole().getRoleName() != RoleName.STAFF;
            if (!isOwner && isNotStaff) {
                throw conflict("Hồ sơ nhân sự liên kết không hợp lệ");
            }
        }

        // ---------- 4. Áp dụng quyết định ----------
        switch (request.decision()) {
            case APPROVE -> {
                requirePending(unit, owner);

                if (!medicalUnitRepo.hasVerificationDocument(medicalUnitId)) {
                    throw conflict("Hồ sơ chưa có giấy tờ xác minh");
                }
                if (owner.getPasswordHash() == null
                        || owner.getPasswordHash().isBlank()
                        || owner.isMustChangePassword()) {
                    throw conflict("Tài khoản chưa có mật khẩu hợp lệ");
                }

                unit.setApprovalStatus(ApprovalStatus.APPROVED);
                unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
                owner.setUserStatus(UserStatus.ACTIVE);
            }
            case REJECT -> {
                requirePending(unit, owner);

                unit.setApprovalStatus(ApprovalStatus.REJECTED);
                unit.setMedicalUnitStatus(MedicalUnitStatus.INACTIVE);
                owner.setUserStatus(UserStatus.REJECTED);
            }
            case SUSPEND -> {
                if (!unit.isOperational()) {
                    throw conflict("Chỉ đình chỉ đơn vị đang hoạt động");
                }
                unit.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
            }
            case REACTIVATE -> {
                if (unit.getApprovalStatus() != ApprovalStatus.APPROVED
                        || unit.getMedicalUnitStatus() != MedicalUnitStatus.SUSPENDED) {
                    throw conflict("Chỉ mở lại đơn vị đã duyệt và đang đình chỉ");
                }
                unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
            }
        }

        // ---------- 5. Ghi thông tin xử lý ----------
        LocalDateTime now = LocalDateTime.now();
        unit.setReviewer(reviewer);
        unit.setReviewedAt(now);
        unit.setReviewReason(request.reason().trim());
        unit.setUpdatedAt(now);
        medicalUnitRepo.save(unit);

        // ---------- 6. Thu hồi phiên đăng nhập ----------
        // Không ghi đè LOCKED/LEFT của nhân sự khi đình chỉ hoặc mở lại đơn vị.
        // Đổi version và thu hồi token để phiên trước đình chỉ không hồi sinh.
        Instant revokedAt = Instant.now();
        for (User member : accounts.values()) {
            member.setTokenVersion(member.getTokenVersion() + 1);
            member.setUpdatedAt(now);
            userRepo.save(member);
            refreshTokenRepo.revokeAllByUserId(member.getUserId(), revokedAt);
        }

        notifications.unitReviewed(unit, request.decision());
        return MedicalUnitResponse.from(unit);
    }

    private Employee requireReviewer(Integer adminId) {
        User admin = userRepo.findByIdForUpdate(adminId)
                .orElseThrow(() ->
                        new AccessDeniedException("Tài khoản ADMIN không hợp lệ"));

        if (admin.getRole() == null
                || admin.getRole().getRoleName() != RoleName.ADMIN
                || admin.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(admin.getEmailVerified())
                || admin.isMustChangePassword()) {
            throw new AccessDeniedException(
                    "Chỉ ADMIN đang hoạt động được xử lý hồ sơ");
        }

        Employee employee = employeeRepo.findByUser_UserId(adminId)
                .orElseThrow(() ->
                        new AccessDeniedException("ADMIN chưa có hồ sơ EMPLOYEE"));

        if (employee.getEmploymentStatus() != EmploymentStatus.ACTIVE
                || employee.getMedicalUnit() != null) {
            throw new AccessDeniedException("Hồ sơ ADMIN không hợp lệ");
        }

        // CHUYỂN TIẾP 02.1: bổ sung kiểm tra quyền được cấp ở 02.4/02.6.
        return employee;
    }

    private MedicalUnit findUnit(Integer id) {
        return medicalUnitRepo.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Không tìm thấy đơn vị y tế"));
    }

    private void requirePending(MedicalUnit unit, User owner) {
        if (unit.getApprovalStatus() != ApprovalStatus.PENDING
                || unit.getMedicalUnitStatus() != MedicalUnitStatus.INACTIVE
                || owner.getUserStatus() != UserStatus.PENDING_APPROVAL
                || !Boolean.TRUE.equals(owner.getEmailVerified())) {
            throw conflict(
                    "Hồ sơ chưa hoàn tất xác minh OTP hoặc không còn chờ duyệt");
        }
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}