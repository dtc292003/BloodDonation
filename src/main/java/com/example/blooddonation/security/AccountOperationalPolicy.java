package com.example.blooddonation.security;

import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.EmploymentStatus;

/** Kiểm tra trạng thái nghiệp vụ; không thay thế kiểm tra USER/JWT/Permission. */
public final class AccountOperationalPolicy {

    private AccountOperationalPolicy() {
    }
    public static boolean allows(User user) {
        if (user == null
                || user.getRole() == null
                || user.getRole().getRoleName() == null) {
            return false;
        }

        Employee employee = user.getEmployee();

        return switch (user.getRole().getRoleName()) {
            case USER -> true;

            case MEDICAL -> user.getMedicalUnit() != null
                    && user.getMedicalUnit().isOperational();

            case STAFF -> employee != null
                    && employee.getEmploymentStatus() == EmploymentStatus.ACTIVE
                    && employee.getMedicalUnit() != null
                    && employee.getMedicalUnit().isOperational();

            case ADMIN -> employee != null
                    && employee.getEmploymentStatus() == EmploymentStatus.ACTIVE
                    && employee.getMedicalUnit() == null;
        };
    }
}