package com.example.blooddonation.dto;

import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.enums.ApprovalStatus;
import com.example.blooddonation.enums.MedicalUnitStatus;
import com.example.blooddonation.enums.UserStatus;
import java.time.LocalDateTime;

public record MedicalUnitResponse(
        Integer medicalUnitId,
        String medicalUnitName,
        String medicalUnitType,
        String licenseNumber,
        String representativeName,
        String representativePhone,
        String unitPhone,
        String unitAddress,
        String description,
        ApprovalStatus approvalStatus,
        MedicalUnitStatus medicalUnitStatus,
        LocalDateTime reviewedAt,
        String reviewReason,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Integer userId,
        String email,
        UserStatus userStatus,
        Integer reviewerId
) {
    public static MedicalUnitResponse from(MedicalUnit m) {
        return new MedicalUnitResponse(m.getMedicalUnitId(), m.getMedicalUnitName(),
                m.getMedicalUnitType(), m.getLicenseNumber(), m.getRepresentativeName(),
                m.getRepresentativePhone(), m.getUnitPhone(), m.getUnitAddress(),
                m.getDescription(), m.getApprovalStatus(), m.getMedicalUnitStatus(),
                m.getReviewedAt(), m.getReviewReason(), m.getCreatedAt(), m.getUpdatedAt(),
                m.getUser().getUserId(), m.getUser().getEmail(), m.getUser().getUserStatus(),
                m.getReviewer() == null ? null : m.getReviewer().getEmployeeId());
    }
}