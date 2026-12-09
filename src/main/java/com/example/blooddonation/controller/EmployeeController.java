package com.example.blooddonation.controller;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.service.EmployeeService;
import com.example.blooddonation.service.StaffService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/employees")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employeeService;
    private final StaffService staffService;

    // ===== Nhân viên =====

    @PostMapping
    public ResponseEntity<StaffInvitationResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateStaffRequest request
    ) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(staffService.createStaff(actorId(jwt), request));
    }

    @GetMapping
    public List<EmployeeResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return employeeService.getStaff(actorId(jwt));
    }

    @GetMapping("/{id}")
    public EmployeeResponse detail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Integer id
    ) {
        return employeeService.getStaffById(actorId(jwt), id);
    }

    @PutMapping("/{id}")
    public EmployeeResponse update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Integer id,
            @Valid @RequestBody EmployeeUpdateRequest request
    ) {
        return employeeService.updateStaff(actorId(jwt), id, request);
    }

    @PatchMapping("/{id}/status")
    public EmployeeResponse status(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Integer id,
            @Valid @RequestBody EmployeeStatusRequest request
    ) {
        return employeeService.changeEmploymentStatus(actorId(jwt), id, request.employmentStatus());
    }

    // ===== Quyền và mật khẩu tạm =====

    @GetMapping("/{id}/permissions")
    public List<PermissionResponse> permissions(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Integer id
    ) {
        return staffService.getStaffPermissions(actorId(jwt), id);
    }

    @PutMapping("/{id}/permissions")
    public List<PermissionResponse> replacePermissions(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Integer id,
            @Valid @RequestBody StaffPermissionsRequest request
    ) {
        return staffService.replaceStaffPermissions(actorId(jwt), id, request);
    }

    @PostMapping("/{id}/temporary-password")
    public StaffInvitationResponse reissue(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Integer id
    ) {
        return staffService.reissueTemporaryPassword(actorId(jwt), id);
    }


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