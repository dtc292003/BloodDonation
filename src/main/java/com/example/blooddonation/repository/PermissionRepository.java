package com.example.blooddonation.repository;

import com.example.blooddonation.entity.Permission;
import com.example.blooddonation.enums.AllowedRole;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PermissionRepository extends JpaRepository<Permission, Integer> {

    Optional<Permission> findByPermissionCode(String code);

    List<Permission> findByAllowedRoleOrderByPermissionCodeAsc(AllowedRole role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Permission p WHERE p.permissionCode = :code")
    Optional<Permission> findByCodeForUpdate(@Param("code") String code);
}