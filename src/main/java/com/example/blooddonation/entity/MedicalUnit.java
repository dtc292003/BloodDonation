package com.example.blooddonation.entity;

import com.example.blooddonation.enums.ApprovalStatus;
import com.example.blooddonation.enums.MedicalUnitStatus;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "medical_unit")
public class MedicalUnit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "medical_unit_id")
    private Integer medicalUnitId;

    @Column(name = "medical_unit_name", nullable = false, length = 200)
    private String medicalUnitName;

    @Column(name = "medical_unit_type", nullable = false, length = 50)
    private String medicalUnitType;

    @Column(name = "license_number", nullable = false, unique = true, length = 80)
    private String licenseNumber;

    @Column(name = "representative_name", nullable = false, length = 150)
    private String representativeName;

    @Column(name = "representative_phone", length = 20)
    private String representativePhone;

    @Column(name = "unit_phone", nullable = false, length = 20)
    private String unitPhone;

    @Column(name = "unit_address", nullable = false, length = 255)
    private String unitAddress;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 30)
    private ApprovalStatus approvalStatus = ApprovalStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "medical_unit_status", nullable = false, length = 30)
    private MedicalUnitStatus medicalUnitStatus = MedicalUnitStatus.INACTIVE;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_reason", columnDefinition = "TEXT")
    private String reviewReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    private Employee reviewer;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
        if (approvalStatus == null) approvalStatus = ApprovalStatus.PENDING;
        if (medicalUnitStatus == null) medicalUnitStatus = MedicalUnitStatus.INACTIVE;
    }

    @PreUpdate
    protected void onUpdate() { updatedAt = LocalDateTime.now(); }

    public boolean isOperational() {
        return approvalStatus == ApprovalStatus.APPROVED
                && medicalUnitStatus == MedicalUnitStatus.ACTIVE;
    }
}