package com.example.blooddonation.entity;

import com.example.blooddonation.enums.BloodRequestStatus;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.PriorityLevel;
import com.example.blooddonation.enums.RequestCreatorType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "blood_request",
        indexes = {
                @Index(name = "idx_blood_request_citizen_id", columnList = "citizen_id"),
                @Index(name = "idx_blood_request_medical_unit_id", columnList = "medical_unit_id"),
                @Index(name = "idx_blood_request_creator_employee", columnList = "creator_employee_id")
        }
)
public class BloodRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_id")
    private Integer requestId;

    @Column(name = "requested_blood_type", nullable = false, length = 10)
    private String requestedBloodType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "donation_type", nullable = false, length = 30)
    private DonationType donationType;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "priority_level", nullable = false, length = 20)
    private PriorityLevel priorityLevel;

    @Column(name = "needed_time", nullable = false)
    private LocalDateTime neededTime;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "request_status", nullable = false, length = 30)
    private BloodRequestStatus requestStatus = BloodRequestStatus.OPEN;

    @Column(name = "contact_name", nullable = false, length = 150)
    private String contactName;

    @Column(name = "contact_phone", nullable = false, length = 20)
    private String contactPhone;

    @Column(name = "required_donors", nullable = false)
    private Integer requiredDonors;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "request_creator_type", nullable = false, length = 20, updatable = false)
    private RequestCreatorType requestCreatorType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "citizen_id",
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_blood_request_citizen")
    )
    private Citizen citizen;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "medical_unit_id",
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_blood_request_medical_unit")
    )
    private MedicalUnit medicalUnit;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "creator_employee_id",
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_blood_request_creator_employee")
    )
    private Employee creatorEmployee;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    }
}