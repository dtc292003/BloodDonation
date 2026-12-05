package com.example.blooddonation.dto;

import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.enums.EmploymentStatus;
import com.example.blooddonation.enums.UserStatus;
import java.time.LocalDate;

public record EmployeeResponse(
        Integer employeeId, Integer userId, Integer medicalUnitId,
        String employeeCode, String fullName, String email,
        String position, String specialization,
        EmploymentStatus employmentStatus, UserStatus userStatus,
        LocalDate joinedAt, LocalDate leftAt
) {
    public static EmployeeResponse from(Employee e) {
        var u = e.getUser();
        return new EmployeeResponse(e.getEmployeeId(), u.getUserId(),
                e.getMedicalUnit() == null ? null : e.getMedicalUnit().getMedicalUnitId(),
                e.getEmployeeCode(), u.getFullName(), u.getEmail(),
                e.getPosition(), e.getSpecialization(), e.getEmploymentStatus(),
                u.getUserStatus(), e.getJoinedAt(), e.getLeftAt());
    }
}