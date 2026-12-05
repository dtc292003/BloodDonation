package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class MedicalRegistrationServiceImpl implements MedicalRegistrationService {

    private static final int MAX_DOCUMENTS = 5;
    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final MedicalUnitRepository medicalUnitRepo;
    private final PasswordEncoder passwordEncoder;
    private final EmailOtpService emailOtpService;
    private final MedicalVerificationDocumentService documentService;

    // Public API

    @Override
    @Transactional
    public MedicalRegisterResponse registerWithDocument(
            MedicalRegisterRequest request,
            MultipartFile document
    ) {
        if (document == null || document.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng tải giấy tờ xác minh cơ sở y tế");
        }
        return registerWithDocuments(request, List.of(document));
    }

    @Override
    @Transactional
    public MedicalRegisterResponse registerWithDocuments(
            MedicalRegisterRequest request,
            List<MultipartFile> documents
    ) {
        // 1. Kiểm tra đầu vào
        if (documents == null
                || documents.isEmpty()
                || documents.size() > MAX_DOCUMENTS
                || documents.stream().anyMatch(f -> f == null || f.isEmpty())) {
            throw new IllegalArgumentException("Vui lòng tải từ 1 đến 5 giấy tờ xác minh hợp lệ");
        }

        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepo.existsByEmail(email)) {
            throw new DuplicateResourceException("Email đã được sử dụng");
        }

        if (request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new IllegalArgumentException("Mật khẩu vượt quá giới hạn BCrypt 72 byte");
        }

        NewMedicalUnitRequest info = request.newMedicalUnit();
        String license = info.licenseNumber().trim();
        if (medicalUnitRepo.existsByLicenseNumber(license)) {
            throw new DuplicateResourceException("Số giấy phép đã được sử dụng");
        }

        Role role = roleRepo.findByRoleName(RoleName.MEDICAL)
                .orElseThrow(() -> new IllegalStateException("Chưa cấu hình Role MEDICAL"));

        // 2. Lưu tài khoản trước, vì MEDICAL_UNIT sở hữu FK user_id bắt buộc.
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setFullName(info.representativeName().trim());
        user.setRole(role);
        user.setEmailVerified(false);
        user.setUserStatus(UserStatus.PENDING_EMAIL);
        User savedUser = userRepo.saveAndFlush(user);

        // 3. Lưu đơn vị y tế
        MedicalUnit unit = new MedicalUnit();
        unit.setMedicalUnitName(info.medicalUnitName().trim());
        unit.setMedicalUnitType(info.medicalUnitType().trim());
        unit.setLicenseNumber(license);
        unit.setRepresentativeName(info.representativeName().trim());
        unit.setRepresentativePhone(optionalText(info.representativePhone()));
        unit.setUnitPhone(info.unitPhone().trim());
        unit.setUnitAddress(info.unitAddress().trim());
        unit.setDescription(optionalText(info.description()));
        unit.setApprovalStatus(ApprovalStatus.PENDING);
        unit.setMedicalUnitStatus(MedicalUnitStatus.INACTIVE);
        unit.setUser(savedUser);        // owning side, ghi FK thực sự
        savedUser.setMedicalUnit(unit); // đồng bộ inverse trong bộ nhớ
        MedicalUnit savedUnit = medicalUnitRepo.saveAndFlush(unit);
        savedUser.setMedicalUnit(savedUnit);

        // 4. Lưu giấy tờ: tất cả file cùng transaction đăng ký;
        //    chỉ phát sự kiện OTP sau khi lưu đủ.
        for (MultipartFile document : documents) {
            documentService.save(savedUnit, document);
        }
        emailOtpService.createAndSendOtp(savedUser.getUserId());

        return new MedicalRegisterResponse(
                savedUser.getUserId(),
                savedUnit.getMedicalUnitId(),
                savedUser.getUserStatus(),
                "Đăng ký thành công. Vui lòng xác minh email và chờ ADMIN phê duyệt."
        );
    }

    private String optionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}