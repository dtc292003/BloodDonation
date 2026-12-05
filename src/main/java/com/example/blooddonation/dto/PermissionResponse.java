package com.example.blooddonation.dto;

import com.example.blooddonation.entity.Permission;
import com.example.blooddonation.enums.AllowedRole;

public record PermissionResponse(
        Integer permissionId,
        String permissionCode,
        String permissionName,
        AllowedRole allowedRole,
        String description
) {

    public static PermissionResponse from(Permission permission) {
        return new PermissionResponse(
                permission.getPermissionId(),
                permission.getPermissionCode(),
                permission.getPermissionName(),
                permission.getAllowedRole(),
                permission.getDescription()
        );
    }
}