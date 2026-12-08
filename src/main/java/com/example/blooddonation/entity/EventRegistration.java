package com.example.blooddonation.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.example.blooddonation.enums.EventRegistrationStatus;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "event_registration",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_event_registration_event_donor", columnNames = {"event_id", "donor_profile_id"}),
                @UniqueConstraint(name = "uk_event_registration_qr_code_token", columnNames = {"qr_code_token"})
        },
        indexes = {
                @Index(name = "idx_event_registration_event_id", columnList = "event_id"),
                @Index(name = "idx_event_registration_slot_id", columnList = "slot_id"),
                @Index(name = "idx_event_registration_donor_profile_id", columnList = "donor_profile_id"),
                @Index(name = "idx_event_registration_checked_in_by_employee_id", columnList = "checked_in_by_employee_id"),
                @Index(name = "idx_event_registration_reviewed_by_employee_id", columnList = "reviewed_by_employee_id")
        }
)
public class EventRegistration {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "registration_id")
    private Integer registrationId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "event_id",
            nullable = false,
            unique = false,
            foreignKey = @ForeignKey(name = "fk_event_registration_event")
    )
    private DonationEvent event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "slot_id",
            nullable = false,
            unique = false,
            foreignKey = @ForeignKey(name = "fk_event_registration_slot")
    )
    private EventTimeSlot slot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "donor_profile_id",
            nullable = false,
            unique = false,
            foreignKey = @ForeignKey(name = "fk_event_registration_donor_profile")
    )
    private DonorProfile donorProfile;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(
            name = "checked_in_by_employee_id",
            nullable = true,
            unique = false,
            foreignKey = @ForeignKey(name = "fk_event_registration_checked_in_by_employee")
    )
    private Employee checkedInByEmployee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_employee_id",
            foreignKey = @ForeignKey(name = "fk_event_registration_reviewed_by_employee"))
    private Employee reviewedByEmployee;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_reason", columnDefinition = "TEXT")
    private String reviewReason;

    @Column(name = "qr_code_token", nullable = true, length = 255)
    private String qrCodeToken;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "registration_status", nullable = false, length = 30)
    private EventRegistrationStatus registrationStatus = EventRegistrationStatus.PENDING;

    @Column(name = "registered_at", nullable = false)
    private LocalDateTime registeredAt;

    @Column(name = "checked_in_at")
    private LocalDateTime checkedInAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now(VN);
        if (registeredAt == null) registeredAt = now;
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now(VN);
    }
}