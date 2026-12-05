package com.example.blooddonation.service;

import com.example.blooddonation.dto.PermissionResponse;
import com.example.blooddonation.enums.AllowedRole;
import com.example.blooddonation.enums.PermissionCode;

import java.util.List;

public interface PermissionService {


    List<PermissionResponse> getCatalog(AllowedRole role);

    List<PermissionResponse> getGrantedPermissions(Integer actorId, Integer targetId);

    boolean hasPermission(Integer userId, PermissionCode code);

    void grantPermission(Integer actorId, Integer targetId, PermissionCode code);

    void revokePermission(Integer actorId, Integer targetId, PermissionCode code);
}