package com.example.blooddonation.dto;
import com.example.blooddonation.enums.PermissionCode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record StaffPermissionsRequest(
        @NotNull @Size(max = 8) List<@NotNull PermissionCode> permissionCodes
) {}