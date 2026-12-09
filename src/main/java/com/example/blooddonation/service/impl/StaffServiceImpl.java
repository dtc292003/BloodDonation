package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class StaffServiceImpl implements StaffService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long TEMP_PASSWORD_HOURS = 24;

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final EmployeeRepository employeeRepo;
    private final PermissionRepository permissionRepo;
    private final PermissionService permissionService;
    private final EmployeeService employeeService;
    private final RefreshTokenRepository refreshTokenRepo;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher publisher;

    // ===== Public API =====

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StaffInvitationResponse createStaff(Integer medicalUserId, CreateStaffRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Thiếu yêu cầu tạo nhân viên");
        }
        String email = normalizeEmail(request.email());
        EnumSet<PermissionCode> codes = validateCodes(request.permissionCodes());

        // Đồng nhất thứ tự khóa với PermissionServiceImpl 02.4: mutex trước USER.
        requireId(medicalUserId);
        lockPermissionGuard();
        User actor = lockUser(medicalUserId);
        MedicalUnit unit = requireMedical(actor);
        validateCatalog(codes);

        if (userRepo.existsByEmail(email)) {
            throw new DuplicateResourceException("Email đã được sử dụng");
        }
        Role role = roleRepo.findByRoleName(RoleName.STAFF)
                .orElseThrow(() -> new IllegalStateException("Thiếu Role STAFF"));

        // Tạo tài khoản với mật khẩu tạm
        String raw = newTemporaryPassword();
        User user = new User();
        user.setEmail(email);
        user.setRole(role);
        user.setEmailVerified(false);
        user.setUserStatus(UserStatus.PENDING_EMAIL);
        user.setMustChangePassword(true);
        user.setPasswordHash(passwordEncoder.encode(raw));
        user.setTemporaryPasswordExpiresAt(LocalDateTime.now().plusHours(TEMP_PASSWORD_HOURS));
        try {
            user = userRepo.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            // Unique email vẫn là lớp bảo vệ cuối cùng khi có đăng ký đồng thời.
            throw new DuplicateResourceException("Xung đột dữ liệu khi tạo tài khoản; kiểm tra email");
        }

        // Tạo hồ sơ nhân viên
        Employee employee = new Employee();
        employee.setUser(user);
        employee.setMedicalUnit(unit);
        employee.setEmployeeCode("STAFF-" + user.getUserId());
        employee.setPosition("Nhân viên");
        employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
        employee.setJoinedAt(LocalDate.now());
        user.setEmployee(employee);
        employee = employeeRepo.saveAndFlush(employee);
        user.setEmployee(employee);

        // REQUIRED: grant tham gia cùng transaction, không tự commit.
        for (PermissionCode code : codes) {
            permissionService.grantPermission(medicalUserId, user.getUserId(), code);
        }

        publisher.publishEvent(new StaffTemporaryPasswordEvent(email, raw));
        return invitation(employee);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionResponse> getStaffCatalog(Integer medicalUserId) {
        requireId(medicalUserId);
        requireMedical(userRepo.findByIdWithRole(medicalUserId).orElseThrow(this::denied));
        return permissionService.getCatalog(AllowedRole.STAFF);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionResponse> getStaffPermissions(Integer medicalUserId, Integer employeeId) {
        // getStaffById đã kiểm tra actor và phạm vi đơn vị.
        var employee = employeeService.getStaffById(medicalUserId, employeeId);
        return permissionService.getGrantedPermissions(medicalUserId, employee.userId());
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<PermissionResponse> replaceStaffPermissions(
            Integer medicalUserId,
            Integer employeeId,
            StaffPermissionsRequest request
    ) {
        if (request == null) {
            throw new IllegalArgumentException("Thiếu danh sách quyền");
        }
        EnumSet<PermissionCode> wanted = validateCodes(request.permissionCodes());
        Employee employee = lockScopedStaff(medicalUserId, employeeId);
        Integer targetId = employee.getUser().getUserId();
        validateCatalog(wanted);

        // Quyền hiện có
        EnumSet<PermissionCode> current = EnumSet.noneOf(PermissionCode.class);
        for (PermissionResponse p : permissionService.getGrantedPermissions(medicalUserId, targetId)) {
            // Nếu có mã ngoài enum, fail an toàn thay vì bỏ qua quyền chưa biết.
            try {
                current.add(PermissionCode.valueOf(p.permissionCode()));
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("Danh mục quyền hiện có không đồng bộ", ex);
            }
        }

        // Tính phần cần thêm và phần cần bỏ
        EnumSet<PermissionCode> additions = wanted.clone();
        additions.removeAll(current);
        if (!additions.isEmpty() && employee.getEmploymentStatus() != EmploymentStatus.ACTIVE) {
            throw new IllegalArgumentException("Chỉ cấp quyền cho nhân viên đang làm việc");
        }
        EnumSet<PermissionCode> removals = current.clone();
        removals.removeAll(wanted);

        for (PermissionCode code : removals) {
            permissionService.revokePermission(medicalUserId, targetId, code);
        }
        for (PermissionCode code : additions) {
            permissionService.grantPermission(medicalUserId, targetId, code);
        }
        return permissionService.getGrantedPermissions(medicalUserId, targetId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StaffInvitationResponse reissueTemporaryPassword(Integer medicalUserId, Integer employeeId) {
        Employee employee = lockScopedStaff(medicalUserId, employeeId);
        User user = employee.getUser();

        if (employee.getEmploymentStatus() != EmploymentStatus.ACTIVE
                || user.getUserStatus() != UserStatus.PENDING_EMAIL
                || Boolean.TRUE.equals(user.getEmailVerified())
                || !user.isMustChangePassword()) {
            throw new IllegalArgumentException(
                    "Chỉ cấp lại mật khẩu tạm cho STAFF chưa kích hoạt đang làm việc");
        }

        // Giới hạn cấp lại 60 giây, dùng thời hạn hiện có, không thêm cột.
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expires = user.getTemporaryPasswordExpiresAt();
        if (expires != null && expires.minusHours(TEMP_PASSWORD_HOURS).plusMinutes(1).isAfter(now)) {
            throw new IllegalArgumentException("Vui lòng đợi 60 giây trước khi cấp lại mật khẩu tạm");
        }

        String raw = newTemporaryPassword();
        user.setPasswordHash(passwordEncoder.encode(raw));
        user.setTemporaryPasswordExpiresAt(now.plusHours(TEMP_PASSWORD_HOURS));
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepo.save(user);
        refreshTokenRepo.revokeAllByUserId(user.getUserId(), Instant.now());

        publisher.publishEvent(new StaffTemporaryPasswordEvent(user.getEmail(), raw));
        return invitation(employee);
    }

    // ===== Helpers: khóa dòng và kiểm tra quyền =====

    private Employee lockScopedStaff(Integer actorId, Integer employeeId) {
        requireId(actorId);
        if (employeeId == null || employeeId <= 0) {
            throw new IllegalArgumentException("EmployeeID không hợp lệ");
        }

        lockPermissionGuard();
        Integer targetId = employeeRepo.findUserIdByEmployeeId(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên"));
        if (Objects.equals(actorId, targetId)) {
            throw denied();
        }

        int first = Math.min(actorId, targetId);
        int second = Math.max(actorId, targetId);
        User a = lockUser(first);
        User b = lockUser(second);
        User actor = actorId == first ? a : b;
        User target = targetId == first ? a : b;

        MedicalUnit unit = requireMedical(actor);
        Employee employee = employeeRepo.findByUser_UserId(targetId).orElseThrow(this::denied);

        if (target.getRole() == null
                || target.getRole().getRoleName() != RoleName.STAFF
                || !Objects.equals(employee.getEmployeeId(), employeeId)
                || employee.getUser() == null
                || !Objects.equals(employee.getUser().getUserId(), targetId)
                || employee.getMedicalUnit() == null
                || !Objects.equals(unit.getMedicalUnitId(), employee.getMedicalUnit().getMedicalUnitId())) {
            throw denied();
        }
        return employee;
    }

    private void lockPermissionGuard() {
        permissionRepo.findByCodeForUpdate(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS.name())
                .orElseThrow(() -> new IllegalStateException("Danh mục quyền chưa được khởi tạo"));
    }

    private User lockUser(Integer id) {
        return userRepo.findByIdForUpdate(id).orElseThrow(this::denied);
    }

    private void requireId(Integer id) {
        if (id == null || id <= 0) {
            throw denied();
        }
    }

    private MedicalUnit requireMedical(User actor) {
        if (actor == null
                || actor.getRole() == null
                || actor.getRole().getRoleName() != RoleName.MEDICAL
                || actor.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(actor.getEmailVerified())
                || actor.isMustChangePassword()
                || !AccountOperationalPolicy.allows(actor)
                || actor.getMedicalUnit().getMedicalUnitId() == null) {
            throw denied();
        }
        return actor.getMedicalUnit();
    }

    // ===== Helpers: kiểm tra dữ liệu =====

    private EnumSet<PermissionCode> validateCodes(List<PermissionCode> values) {
        if (values == null || values.size() > 8) {
            throw new IllegalArgumentException("Danh sách quyền không hợp lệ");
        }
        EnumSet<PermissionCode> codes = EnumSet.noneOf(PermissionCode.class);
        for (PermissionCode code : values) {
            if (code == null || code.getAllowedRole() != AllowedRole.STAFF || !codes.add(code)) {
                throw new IllegalArgumentException("Chỉ chọn quyền STAFF hợp lệ, không trùng lặp");
            }
        }
        return codes;
    }

    private void validateCatalog(EnumSet<PermissionCode> codes) {
        for (PermissionCode code : codes) {
            Permission p = permissionRepo.findByPermissionCode(code.name())
                    .orElseThrow(() -> new IllegalStateException(
                            "Thiếu quyền trong danh mục: " + code.name()));
            if (p.getAllowedRole() != AllowedRole.STAFF) {
                throw new IllegalStateException("Danh mục quyền không đồng bộ");
            }
        }
    }

    private String normalizeEmail(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Email không hợp lệ");
        }
        String email = value.trim().toLowerCase(Locale.ROOT);
        // Controller còn kiểm tra @Email; không yêu cầu domain công việc cụ thể.
        if (email.length() > 255 || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new IllegalArgumentException("Email không hợp lệ");
        }
        return email;
    }

    // ===== Helpers: tiện ích =====

    private String newTemporaryPassword() {
        String characters =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZ" +
                        "abcdefghijklmnopqrstuvwxyz" +
                        "0123456789" +
                        "!@#$%&*?";

        String password;

        do {
            StringBuilder builder = new StringBuilder(7);

            for (int i = 0; i < 7; i++) {
                builder.append(characters.charAt(
                        RANDOM.nextInt(characters.length())
                ));
            }

            password = builder.toString();

        } while (
                !password.matches(".*[A-Z].*") ||
                        !password.matches(".*[a-z].*") ||
                        !password.matches(".*[0-9].*") ||
                        !password.matches(".*[!@#$%&*?].*")
        );

        return password;
    }

    private StaffInvitationResponse invitation(Employee employee) {
        return new StaffInvitationResponse(
                EmployeeResponse.from(employee),
                employee.getUser().getTemporaryPasswordExpiresAt(),
                "Đã lưu tài khoản/mật khẩu tạm; hệ thống gửi email sau khi lưu thành công."
        );
    }

    private AccessDeniedException denied() {
        return new AccessDeniedException("Không có quyền quản lý nhân viên này");
    }
}