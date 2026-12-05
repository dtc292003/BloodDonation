package com.example.blooddonation.service;

import com.example.blooddonation.dto.EmployeeResponse;
import com.example.blooddonation.dto.EmployeeUpdateRequest;
import com.example.blooddonation.enums.EmploymentStatus;
import java.util.List;

public interface EmployeeService {
    List<EmployeeResponse> getStaff(Integer medicalUserId);
    EmployeeResponse getStaffById(Integer medicalUserId, Integer employeeId);
    EmployeeResponse updateStaff(Integer medicalUserId, Integer employeeId,
                                 EmployeeUpdateRequest request);
    EmployeeResponse changeEmploymentStatus(Integer medicalUserId, Integer employeeId,
                                            EmploymentStatus status);
}