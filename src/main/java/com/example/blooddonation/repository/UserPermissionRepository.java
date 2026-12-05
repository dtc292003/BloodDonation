package com.example.blooddonation.repository;

import com.example.blooddonation.entity.UserPermission;
import com.example.blooddonation.entity.UserPermissionId;
import com.example.blooddonation.enums.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface UserPermissionRepository
        extends JpaRepository<UserPermission, UserPermissionId> {

    List<UserPermission> findByUser_UserIdOrderByPermission_PermissionCodeAsc(Integer userId);

    boolean existsByUser_UserIdAndPermission_PermissionCodeAndPermission_AllowedRole(
            Integer userId,
            String code,
            AllowedRole role
    );

    @Query("""
            SELECT u.userId FROM UserPermission up
            JOIN up.user u
            JOIN u.employee e
            JOIN up.permission p
            WHERE u.role.roleName = :roleName
              AND u.userStatus = :userStatus
              AND u.emailVerified = true
              AND u.mustChangePassword = false
              AND u.passwordHash IS NOT NULL
              AND u.passwordHash <> ''
              AND e.employmentStatus = :employmentStatus
              AND e.medicalUnit IS NULL
              AND p.allowedRole = :allowedRole
              AND p.permissionCode IN :codes
            GROUP BY u.userId
            HAVING COUNT(DISTINCT p.permissionCode) = :requiredCount
            """)
    List<Integer> findFullyPrivilegedAdminIds(
            @Param("roleName") RoleName roleName,
            @Param("userStatus") UserStatus userStatus,
            @Param("employmentStatus") EmploymentStatus employmentStatus,
            @Param("allowedRole") AllowedRole allowedRole,
            @Param("codes") Collection<String> codes,
            @Param("requiredCount") long requiredCount
    );
}