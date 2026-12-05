package com.example.blooddonation.entity;

import com.example.blooddonation.enums.MatchStatus;
import com.example.blooddonation.enums.MatchType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity(name = "BloodMatch")
@Table(
        name = "blood_match",
        indexes = {
                @Index(name = "idx_blood_match_request", columnList = "request_id"),
                @Index(name = "idx_blood_match_donor", columnList = "donor_id")
        }
)
public class Match {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "match_id")
    private Integer matchId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "request_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_blood_match_request")
    )
    private BloodRequest request;

    // FK trỏ tới PK hiện tại donor_profile.donor_profile_id.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "donor_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_blood_match_donor")
    )
    private DonorProfile donorProfile;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "match_type", nullable = false, length = 20)
    private MatchType matchType;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "match_status", nullable = false, length = 30)
    private MatchStatus matchStatus = MatchStatus.PENDING;

    @Column(name = "match_date", nullable = false)
    private LocalDateTime matchDate;

    @Column(name = "responded_at")
    private LocalDateTime respondedAt;

    @Column(name = "accepted_date")
    private LocalDateTime acceptedDate;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(name = "close_reason", columnDefinition = "TEXT")
    private String closeReason;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (matchDate == null) {
            matchDate = now;
        }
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