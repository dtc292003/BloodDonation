package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.UserService;

import com.example.blooddonation.dto.UserUpdateRequest;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.ActionType;
import com.example.blooddonation.enums.AllowedRole;
import com.example.blooddonation.enums.EmploymentStatus;
import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.repository.PermissionRepository;
import com.example.blooddonation.repository.UserPermissionRepository;
import com.example.blooddonation.security.AccountOperationalPolicy;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Isolation;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.RefreshTokenRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.dto.UserResponse;

import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional
public class UserServiceImpl implements UserService {

    private final UserRepository userRepo;
    private final RefreshTokenRepository refreshTokenRepo;
    private final PermissionRepository permissionRepo;
    private final UserPermissionRepository userPermissionRepo;

    // Fill All
    @Override
    @Transactional(readOnly = true)
    public List<UserResponse> getAllUser() {
        return userRepo.findAll()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // Find By Id
    @Override
    @Transactional(readOnly = true)
    public User getById(Integer id) {

        return userRepo.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy người dùng với ID: " + id
                        )
                );
    }

    // Change entity by dto
    private UserResponse toResponse(User user) {
        return new UserResponse(
                user.getUserId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getDateOfBirth(),
                user.getAddress(),
                user.getGender(),
                user.getAvatarUrl(),
                user.getEmailVerified(),
                user.getUserStatus(),
                user.getRole().getRoleName()
        );
    }
    @Override
    @Transactional(readOnly = true)
    public UserResponse getUserResponse(Integer id){
        User user = getById(id);
        return toResponse(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getUserResponseByEmail(String email){
        User user = getByEmail(email);
        return toResponse(user);
    }
    // UPDATE USER PROFILE
    @Override
    public UserResponse updateUser(Integer id, UserUpdateRequest request) {
        // Cùng khóa USER với đổi mật khẩu, đổi quyền và khóa tài khoản.
        User user = userRepo.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
        if (user.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(user.getEmailVerified())
                || user.isMustChangePassword() || !AccountOperationalPolicy.allows(user)) {
            throw new AccessDeniedException("Tài khoản không còn hoạt động");
        }

        user.setFullName(request.fullName());
        user.setPhoneNumber(request.phoneNumber());
        user.setDateOfBirth(request.dateOfBirth());
        user.setGender(request.gender());
        user.setAvatarUrl(request.avatarUrl());
        user.setAddress(request.address());
        user.setUpdatedAt(LocalDateTime.now());

        User updateUser=userRepo.save(user);

        return toResponse(updateUser);
    }

    // FIND BY EMAIL
    @Override
    @Transactional(readOnly = true)
    public User getByEmail(String email) {

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email không được để trống");
        }

        return userRepo.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy người dùng với email: " + email
                        )
                );
    }

    // Change Status
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public User changeStatusByAdmin(
            Integer targetUserId,
            Integer adminId,
            ActionType action,
            String reason
    ) {
        if (action == null) {
            throw new IllegalArgumentException(
                    "Hành động không được để trống"
            );
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException(
                    "Vui lòng nhập lý do thực hiện"
            );
        }
        if (action != ActionType.LOCK && action != ActionType.UNLOCK) {
            throw new IllegalArgumentException(
                    "Xét duyệt MEDICAL phải thực hiện tại module đơn vị y tế"
            );
        }
        if (adminId == null || adminId <= 0 || targetUserId == null || targetUserId <= 0
                || Objects.equals(adminId, targetUserId)) {
            throw new AccessDeniedException("Không được tự khóa/mở khóa tài khoản");
        }

        // Cùng guard và thứ tự khóa với PermissionServiceImpl (Module 02.4).
        permissionRepo.findByCodeForUpdate(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS.name())
                .orElseThrow(() -> new IllegalStateException("Danh mục quyền chưa được khởi tạo"));
        int first = Math.min(adminId, targetUserId);
        int second = Math.max(adminId, targetUserId);
        User firstUser = lockUser(first, adminId);
        User secondUser = lockUser(second, adminId);
        User admin = Objects.equals(adminId, first) ? firstUser : secondUser;
        User targetUser = Objects.equals(targetUserId, first) ? firstUser : secondUser;

        if (admin.getRole() == null || admin.getRole().getRoleName() != RoleName.ADMIN
                || admin.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(admin.getEmailVerified()) || admin.isMustChangePassword()
                || !AccountOperationalPolicy.allows(admin)
                || !holdsAdminPermission(adminId, PermissionCode.ADMIN_MANAGE_USERS)) {
            throw new AccessDeniedException("Không có quyền quản lý tài khoản");
        }
        if (targetUser.getRole() == null || targetUser.getRole().getRoleName() == null) {
            throw new IllegalArgumentException("Role tài khoản đích không hợp lệ");
        }
        boolean adminTarget = targetUser.getRole().getRoleName() == RoleName.ADMIN;
        // Đề xuất: thao tác lên ADMIN khác cần thêm quyền quản lý ADMIN.
        if (adminTarget && !holdsAdminPermission(adminId, PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS)) {
            throw new AccessDeniedException("Không có quyền quản lý tài khoản ADMIN khác");
        }

        UserStatus oldStatus = targetUser.getUserStatus();
        UserStatus newStatus;
        switch (action) {
            case LOCK -> {
                if (oldStatus != UserStatus.ACTIVE) {
                    throw new IllegalArgumentException(
                            "Chỉ được khóa tài khoản đang hoạt động"
                    );
                }
                if (adminTarget) {
                    // Kiểm tra trước khi cập nhật; guard vẫn được giữ tới commit.
                    List<String> codes = PermissionCode.adminCodes();
                    boolean anotherFullAdmin = userPermissionRepo.findFullyPrivilegedAdminIds(
                                    RoleName.ADMIN, UserStatus.ACTIVE, EmploymentStatus.ACTIVE,
                                    AllowedRole.ADMIN, codes, (long) codes.size())
                            .stream().anyMatch(id -> !Objects.equals(id, targetUserId));
                    if (!anotherFullAdmin) {
                        throw new IllegalArgumentException("Phải duy trì ít nhất một ADMIN toàn quyền đang hoạt động");
                    }
                }
                newStatus = UserStatus.LOCKED;
            }
            case UNLOCK -> {
                if (oldStatus != UserStatus.LOCKED) {
                    throw new IllegalArgumentException(
                            "Chỉ được mở khóa tài khoản đang bị khóa"
                    );
                }
                if (targetUser.isMustChangePassword()
                        || !Boolean.TRUE.equals(targetUser.getEmailVerified())
                        || targetUser.getPasswordHash() == null
                        || targetUser.getPasswordHash().isBlank()) {
                    throw new IllegalArgumentException(
                            "Tài khoản chưa hoàn tất xác thực hoặc kích hoạt"
                    );
                }
                // Không mở khóa nhân viên đã nghỉ việc; giữ nguyên EmploymentStatus.
                if ((targetUser.getRole().getRoleName() == RoleName.STAFF || adminTarget)
                        && (targetUser.getEmployee() == null
                        || targetUser.getEmployee().getEmploymentStatus() == EmploymentStatus.LEFT
                        || targetUser.getEmployee().getEmploymentStatus() == null)) {
                    throw new IllegalArgumentException("Hồ sơ nhân sự không hợp lệ hoặc đã nghỉ việc");
                }
                if (adminTarget && !AccountOperationalPolicy.allows(targetUser)) {
                    throw new IllegalArgumentException("Hồ sơ ADMIN chưa đủ điều kiện hoạt động");
                }
                newStatus = UserStatus.ACTIVE;
            }

            default -> throw new IllegalArgumentException(
                    "Hành động không hợp lệ"
            );
        }
        LocalDateTime now = LocalDateTime.now();

        targetUser.setUserStatus(newStatus);
        targetUser.setUpdatedAt(now);
        targetUser.setTokenVersion(targetUser.getTokenVersion() + 1);

        User updatedUser = userRepo.save(targetUser);

        refreshTokenRepo.revokeAllByUserId(
                targetUser.getUserId(),
                Instant.now()
        );

        return updatedUser;
    }

    private User lockUser(Integer id, Integer actorId) {
        return userRepo.findByIdForUpdate(id).orElseThrow(() -> {
            if (Objects.equals(id, actorId)) return new AccessDeniedException("Không có quyền quản lý tài khoản");
            return new ResourceNotFoundException("Không tìm thấy người dùng với ID: " + id);
        });
    }

    private boolean holdsAdminPermission(Integer id, PermissionCode code) {
        return userPermissionRepo.existsByUser_UserIdAndPermission_PermissionCodeAndPermission_AllowedRole(
                id, code.name(), AllowedRole.ADMIN);
    }
}