package com.example.blooddonation.entity;

import com.example.blooddonation.enums.DonationStatus;
import com.example.blooddonation.enums.DonationType;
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
        name = "donation_record",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_donation_record_screening",
                columnNames = "screening_id"
        ),
        indexes = @Index(
                name = "idx_donation_record_employee",
                columnList = "employee_id"
        )
)
public class DonationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "donation_id")
    private Integer donationId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "screening_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_donation_record_screening")
    )
    private HealthScreening screening;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "employee_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_donation_record_employee")
    )
    private Employee employee;

    @Column(name = "donation_date", nullable = false, updatable = false)
    private LocalDateTime donationDate;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "donation_type", nullable = false, length = 20)
    private DonationType donationType;

    @Column(name = "volume_ml")
    private Integer volumeMl;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "donation_status", nullable = false, length = 25)
    private DonationStatus donationStatus = DonationStatus.IN_PROGRESS;

    @Column(name = "health_status", length = 30)
    private String healthStatus;

    @Column(name = "abort_reason", columnDefinition = "TEXT")
    private String abortReason;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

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