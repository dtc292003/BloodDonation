package com.example.blooddonation.repository;

import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.enums.ApprovalStatus;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.enums.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface MedicalUnitRepository extends JpaRepository<MedicalUnit, Integer> {
    List<MedicalUnit> findByApprovalStatus(ApprovalStatus status);
    boolean existsByLicenseNumber(String licenseNumber);
    Optional<MedicalUnit> findByUser_UserId(Integer userId);

    @Query("""
        SELECT m FROM MedicalUnit m JOIN FETCH m.user u
        WHERE m.approvalStatus = :approval AND u.userStatus = :status
          AND u.emailVerified = true AND u.role.roleName = :role
        """)
    List<MedicalUnit> findReadyForReview(@Param("approval") ApprovalStatus approval,
                                         @Param("status") UserStatus status,
                                         @Param("role") RoleName role);

    @Query("""
        SELECT CASE WHEN COUNT(d) > 0 THEN true ELSE false END
        FROM MedicalVerificationDocument d WHERE d.medicalUnit.medicalUnitId = :id
        """)
    boolean hasVerificationDocument(@Param("id") Integer id);

    @Query("SELECT m.user.userId FROM MedicalUnit m WHERE m.medicalUnitId = :id")
    Optional<Integer> findOwnerId(@Param("id") Integer id);
}