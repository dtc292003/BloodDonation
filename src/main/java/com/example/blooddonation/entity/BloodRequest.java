package com.example.blooddonation.entity;

import com.example.blooddonation.enums.*;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "blood_request",
        indexes = {
                @Index(name = "idx_blood_request_citizen_id", columnList = "citizen_id"),
                @Index(name = "idx_blood_request_medical_unit_id", columnList = "medical_unit_id")
        }
)
public class BloodRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_id")
    private Integer requestId;

    // ===== Nhóm máu cần =====

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "abo_group", nullable = false, length = 2)
    private ABOGroup aboGroup;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "rh_factor", nullable = false, length = 20)
    private RhFactor rhFactor;

    @Column(name = "required_donors", nullable = false)
    private Integer requiredDonors;

    // ===== Cơ sở / vị trí =====

    @Column(name = "facility_name", nullable = false, length = 150)
    private String facilityName;

    @Column(name = "facility_address", nullable = false, length = 255)
    private String facilityAddress;

    @Column(name = "latitude", precision = 10, scale = 7)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 10, scale = 7)
    private BigDecimal longitude;

    // ===== Nội dung / trạng thái =====

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "priority_level", nullable = false, length = 20)
    private PriorityLevel priorityLevel;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "request_status", nullable = false, length = 25)
    private BloodRequestStatus requestStatus = BloodRequestStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "publish_status", nullable = false, length = 20)
    private PublishStatus publishStatus = PublishStatus.DRAFT;

    // ===== Thời gian =====

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    // ===== Relationships =====

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "citizen_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_blood_request_citizen")
    )
    private Citizen citizen;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "medical_unit_id",
            foreignKey = @ForeignKey(name = "fk_blood_request_medical_unit")
    )
    private MedicalUnit medicalUnit;

    // ===== Lifecycle callbacks =====

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}