package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.PermissionResponse;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.PermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PermissionServiceImpl implements PermissionService {

    private final PermissionRepository permissionRepo;
    private final UserPermissionRepository userPermissionRepo;
    private final UserRepository userRepo;
    private final RefreshTokenRepository refreshTokenRepo;


    @Override
    @Transactional(readOnly = true)
    public List<PermissionResponse> getCatalog(AllowedRole role) {
        if (role == null) {
            throw new IllegalArgumentException("Thiếu AllowedRole");
        }
        return permissionRepo.findByAllowedRoleOrderByPermissionCodeAsc(role)
                .stream()
                .map(PermissionResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionResponse> getGrantedPermissions(Integer actorId, Integer targetId) {
        User actor = load(actorId);
        requireActive(actor);

        boolean self = Objects.equals(actorId, targetId);
        User target = self ? actor : load(targetId);

        if (self) {
            if (role(actor) != RoleName.ADMIN && role(actor) != RoleName.STAFF) {
                // USER/MEDICAL chỉ có quyền mặc định theo Role.
                return List.of();
            }
        } else {
            requireManager(actor, target);
        }

        return userPermissionRepo.findByUser_UserIdOrderByPermission_PermissionCodeAsc(targetId)
                .stream()
                .map(UserPermission::getPermission)
                .filter(p -> role(target).name().equals(p.getAllowedRole().name()))
                .map(PermissionResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasPermission(Integer userId, PermissionCode code) {
        if (userId == null || userId <= 0 || code == null) {
            return false;
        }
        return userRepo.findByIdWithRole(userId)
                .filter(this::isActive)
                .map(u -> holds(u, code))
                .orElse(false);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void grantPermission(Integer actorId, Integer targetId, PermissionCode code) {
        change(actorId, targetId, code, true);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revokePermission(Integer actorId, Integer targetId, PermissionCode code) {
        change(actorId, targetId, code, false);
    }

    // Cấp / thu hồi quyền

    private void change(Integer actorId, Integer targetId, PermissionCode code, boolean grant) {
        // 1. Kiểm tra đầu vào
        if (actorId == null || actorId <= 0
                || targetId == null || targetId <= 0
                || Objects.equals(actorId, targetId)) {
            throw denied();
        }
        if (code == null) {
            throw new IllegalArgumentException("Thiếu PermissionCode");
        }


        permissionRepo.findByCodeForUpdate(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS.name())
                .orElseThrow(() -> new IllegalStateException("Danh mục quyền chưa được khởi tạo"));

        int first = Math.min(actorId, targetId);
        int second = Math.max(actorId, targetId);
        User firstUser = userRepo.findByIdForUpdate(first).orElseThrow(this::denied);
        User secondUser = userRepo.findByIdForUpdate(second).orElseThrow(this::denied);
        User actor = Objects.equals(actorId, first) ? firstUser : secondUser;
        User target = Objects.equals(targetId, first) ? firstUser : secondUser;

        // 3. Kiểm tra quyền của người thực hiện
        requireActive(actor);
        requireManager(actor, target);

        if (!role(target).name().equals(code.getAllowedRole().name())) {
            throw denied();
        }
        if (role(actor) == RoleName.ADMIN && !holds(actor, code)) {
            throw denied();
        }
        if (grant && target.getEmployee().getEmploymentStatus() != EmploymentStatus.ACTIVE) {
            throw new IllegalArgumentException("Chỉ cấp quyền cho nhân viên đang làm việc");
        }

        // 4. Tìm quyền trong catalog
        Permission permission = permissionRepo.findByPermissionCode(code.name())
                .orElseThrow(() -> new IllegalStateException(
                        "Thiếu quyền trong danh mục: " + code.name()));
        if (permission.getAllowedRole() != code.getAllowedRole()) {
            throw new IllegalStateException("AllowedRole của danh mục không khớp");
        }

        // 5. Cấp hoặc thu hồi
        UserPermissionId id = new UserPermissionId(targetId, permission.getPermissionId());
        boolean exists = userPermissionRepo.existsById(id);
        if (grant == exists) {
            return; // idempotent, không tăng tokenVersion nếu không đổi quyền
        }

        if (grant) {
            userPermissionRepo.saveAndFlush(new UserPermission(target, permission));
        } else {
            userPermissionRepo.deleteById(id);
            userPermissionRepo.flush();
            if (role(target) == RoleName.ADMIN && fullAdminIds().isEmpty()) {
                // Runtime exception: rollback việc xóa quyền.
                throw new IllegalArgumentException(
                        "Phải duy trì ít nhất một ADMIN toàn quyền đang hoạt động");
            }
        }

        // 6. Vô hiệu hóa token cũ để quyền mới có hiệu lực ngay
        target.setTokenVersion(target.getTokenVersion() + 1);
        userRepo.save(target);
        refreshTokenRepo.revokeAllByUserId(targetId, Instant.now());
    }


    private List<Integer> fullAdminIds() {
        List<String> codes = PermissionCode.adminCodes();
        return userPermissionRepo.findFullyPrivilegedAdminIds(
                RoleName.ADMIN,
                UserStatus.ACTIVE,
                EmploymentStatus.ACTIVE,
                AllowedRole.ADMIN,
                codes,
                (long) codes.size()
        );
    }

    private User load(Integer userId) {
        if (userId == null || userId <= 0) {
            throw denied();
        }
        return userRepo.findByIdWithRole(userId).orElseThrow(this::denied);
    }

    private RoleName role(User u) {
        if (u == null || u.getRole() == null || u.getRole().getRoleName() == null) {
            throw denied();
        }
        return u.getRole().getRoleName();
    }

    private boolean isActive(User u) {
        return u != null
                && u.getUserStatus() == UserStatus.ACTIVE
                && Boolean.TRUE.equals(u.getEmailVerified())
                && !u.isMustChangePassword()
                && AccountOperationalPolicy.allows(u);
    }

    private void requireActive(User u) {
        if (!isActive(u)) {
            throw denied();
        }
    }

    private boolean holds(User u, PermissionCode code) {
        return role(u).name().equals(code.getAllowedRole().name())
                && userPermissionRepo
                .existsByUser_UserIdAndPermission_PermissionCodeAndPermission_AllowedRole(
                        u.getUserId(), code.name(), code.getAllowedRole());
    }

    private void requireManager(User actor, User target) {
        if (target.getEmployee() == null) {
            throw denied();
        }

        // MEDICAL quản lý STAFF cùng đơn vị
        if (role(actor) == RoleName.MEDICAL && role(target) == RoleName.STAFF) {
            var ownerUnit = actor.getMedicalUnit();
            var staffUnit = target.getEmployee().getMedicalUnit();
            if (ownerUnit != null
                    && staffUnit != null
                    && ownerUnit.getMedicalUnitId() != null
                    && Objects.equals(ownerUnit.getMedicalUnitId(), staffUnit.getMedicalUnitId())) {
                return;
            }
        }

        // ADMIN có quyền ADMIN_MANAGE_ADMIN_PERMISSIONS quản lý ADMIN khác
        if (role(actor) == RoleName.ADMIN
                && role(target) == RoleName.ADMIN
                && target.getEmployee().getMedicalUnit() == null
                && holds(actor, PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS)) {
            return;
        }

        throw denied();
    }

    private AccessDeniedException denied() {
        return new AccessDeniedException("Không có quyền quản lý phân quyền tài khoản này");
    }
}