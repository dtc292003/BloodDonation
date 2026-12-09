package com.example.blooddonation.entity;

import com.example.blooddonation.enums.BloodTestConclusion;
import com.example.blooddonation.enums.BloodTestResult;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "blood_test",
        indexes = {
                @Index(name = "idx_blood_test_donation_id", columnList = "donation_id"),
                @Index(name = "idx_blood_test_employee_id", columnList = "employee_id")
        }
)
public class BloodTest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "test_id")
    private Integer testId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "donation_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_blood_test_donation")
    )
    private DonationRecord donation;

    // Nhân viên lập phiếu ban đầu, độc lập với nhân viên ghi nhận hiến máu.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "employee_id",
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_blood_test_employee")
    )
    private Employee employee;

    @Column(name = "hemoglobin", precision = 5, scale = 2)
    private BigDecimal hemoglobin;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "hiv", nullable = false, length = 20)
    private BloodTestResult hiv = BloodTestResult.NOT_TESTED;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "hepatitis_b", nullable = false, length = 20)
    private BloodTestResult hepatitisB = BloodTestResult.NOT_TESTED;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "hepatitis_c", nullable = false, length = 20)
    private BloodTestResult hepatitisC = BloodTestResult.NOT_TESTED;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "syphilis", nullable = false, length = 20)
    private BloodTestResult syphilis = BloodTestResult.NOT_TESTED;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "conclusion", nullable = false, length = 20)
    private BloodTestConclusion conclusion = BloodTestConclusion.PENDING_REVIEW;

    @Column(name = "test_date", nullable = false)
    private LocalDateTime testDate;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "test_blood_type", length = 10)
    private String testBloodType;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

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