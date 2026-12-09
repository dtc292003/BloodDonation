package com.example.blooddonation.dto;

import com.example.blooddonation.enums.PermissionCode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateStaffRequest(
        @NotBlank @Email @Size(max = 255)
        String email,

        @NotNull @Size(max = 8)
        List<@NotNull PermissionCode> permissionCodes
) {
}