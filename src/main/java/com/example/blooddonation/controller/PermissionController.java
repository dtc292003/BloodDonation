package com.example.blooddonation.controller;

import com.example.blooddonation.dto.PermissionResponse;
import com.example.blooddonation.service.StaffService;
import com.example.blooddonation.service.PermissionService;
import com.example.blooddonation.enums.AllowedRole;
import com.example.blooddonation.enums.PermissionCode;
import org.springframework.http.ResponseEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/permissions")
@RequiredArgsConstructor
public class PermissionController {

    private final StaffService staffService;
    private final PermissionService permissionService;

    // Danh sách quyền STAFF mà MEDICAL có thể cấp cho nhân viên.
    @GetMapping("/staff")
    public List<PermissionResponse> staffCatalog(@AuthenticationPrincipal Jwt jwt) {
        return staffService.getStaffCatalog(actorId(jwt));
    }

    @GetMapping("/me")
    public List<PermissionResponse> myPermissions(@AuthenticationPrincipal Jwt jwt) {
        Integer id = actorId(jwt);
        return permissionService.getGrantedPermissions(id, id);
    }

    @GetMapping("/admin")
    public List<PermissionResponse> adminCatalog(@AuthenticationPrincipal Jwt jwt) {
        requireAdminManager(jwt);
        return permissionService.getCatalog(AllowedRole.ADMIN);
    }

    @GetMapping("/admins/{userId}")
    public List<PermissionResponse> adminPermissions(@AuthenticationPrincipal Jwt jwt,
                                                     @PathVariable("userId") Integer userId) {
        return permissionService.getGrantedPermissions(requireAdminManager(jwt), userId);
    }

    @PutMapping("/admins/{userId}/{code}")
    public ResponseEntity<Void> grantAdminPermission(@AuthenticationPrincipal Jwt jwt,
                                                     @PathVariable("userId") Integer userId, @PathVariable("code") PermissionCode code) {
        Integer actor = requireAdminManager(jwt);
        if (code.getAllowedRole() != AllowedRole.ADMIN) throw denied();
        permissionService.grantPermission(actor, userId, code);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/admins/{userId}/{code}")
    public ResponseEntity<Void> revokeAdminPermission(@AuthenticationPrincipal Jwt jwt,
                                                      @PathVariable("userId") Integer userId, @PathVariable("code") PermissionCode code) {
        Integer actor = requireAdminManager(jwt);
        if (code.getAllowedRole() != AllowedRole.ADMIN) throw denied();
        permissionService.revokePermission(actor, userId, code);
        return ResponseEntity.noContent().build();
    }

    private Integer requireAdminManager(Jwt jwt) {
        Integer id = actorId(jwt);
        if (!permissionService.hasPermission(id, PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS)) {
            throw denied();
        }
        return id;
    }

    private AccessDeniedException denied() {
        return new AccessDeniedException("Không có quyền quản lý Permission ADMIN");
    }

    // Lấy ID người đang đăng nhập từ claim "sub" của JWT.
    private Integer actorId(Jwt jwt) {
        try {
            int id = Integer.parseInt(jwt == null ? null : jwt.getSubject());
            if (id <= 0) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException ex) {
            throw new AccessDeniedException("Token không hợp lệ");
        }
    }
}