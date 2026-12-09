package com.example.blooddonation.service;
import com.example.blooddonation.dto.*;
import java.util.List;

public interface StaffService {
    StaffInvitationResponse createStaff(Integer medicalUserId, CreateStaffRequest request);
    StaffInvitationResponse reissueTemporaryPassword(Integer medicalUserId, Integer employeeId);
    List<PermissionResponse> getStaffCatalog(Integer medicalUserId);
    List<PermissionResponse> getStaffPermissions(Integer medicalUserId, Integer employeeId);
    List<PermissionResponse> replaceStaffPermissions(Integer medicalUserId, Integer employeeId,
                                                     StaffPermissionsRequest request);
}