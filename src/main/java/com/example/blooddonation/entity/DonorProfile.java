package com.example.blooddonation.entity;

import com.example.blooddonation.enums.ABOGroup;
import com.example.blooddonation.enums.BloodTypeSource;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.DonorAvailabilityStatus;
import com.example.blooddonation.enums.DonorStatus;
import com.example.blooddonation.enums.RhFactor;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "donor_profile",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_donor_profile_citizen", columnNames = {"citizen_id"})
        }
)
public class DonorProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "donor_profile_id")
    private Integer donorProfileId;

    // ===== Nhóm máu =====

    // CDM V5.1: nullable trong giai đoạn chuyển tiếp dữ liệu cũ.
    @Column(name = "blood_type_name", length = 10)
    private String bloodTypeName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "blood_type_source", nullable = false, length = 25)
    private BloodTypeSource bloodTypeSource = BloodTypeSource.UNKNOWN;

    @Column(name = "blood_type_updated_at")
    private LocalDateTime bloodTypeUpdatedAt;

    // Legacy: không dùng cho API mới.
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "abo_group", length = 2)
    private ABOGroup aboGroup;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "rh_factor", nullable = false, length = 20)
    private RhFactor rhFactor = RhFactor.UNKNOWN;

    // ===== Thể trạng =====

    @Column(name = "height", nullable = false, precision = 5, scale = 2)
    private BigDecimal height;

    @Column(name = "weight", nullable = false, precision = 5, scale = 2)
    private BigDecimal weight;

    // ===== Trạng thái hiến / ghép =====

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "donor_status", nullable = false, length = 30)
    private DonorStatus donorStatus;

    @Column(name = "is_available_for_matching", nullable = false)
    private Boolean availableForMatching;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "availability_status", nullable = false, length = 20)
    private DonorAvailabilityStatus availabilityStatus = DonorAvailabilityStatus.UNAVAILABLE;

    // ===== Lịch sử hiến =====

    @Column(name = "self_reported_last_donation_date")
    private LocalDate selfReportedLastDonationDate;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "self_reported_donation_type", length = 30)
    private DonationType selfReportedDonationType;

    @Column(name = "last_donation_date")
    private LocalDate lastDonationDate;

    @Column(name = "next_eligible_date")
    private LocalDate nextEligibleDate;

    // ===== Vị trí =====

    @Column(name = "latitude", precision = 10, scale = 7)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 10, scale = 7)
    private BigDecimal longitude;

    @Column(name = "location_updated_at")
    private LocalDateTime locationUpdatedAt;

    // ===== Audit =====

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    // ===== Relationships =====

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "citizen_id",
            nullable = false,
            unique = true,
            foreignKey = @ForeignKey(name = "fk_donor_profile_citizen")
    )
    private Citizen citizen;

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