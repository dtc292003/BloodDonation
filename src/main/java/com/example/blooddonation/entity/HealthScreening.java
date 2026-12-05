package com.example.blooddonation.entity;

import com.example.blooddonation.enums.ScreeningConclusion;
import com.example.blooddonation.service.HealthScreeningPolicy;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "health_screening", uniqueConstraints = {
        @UniqueConstraint(name = "uk_health_screening_registration", columnNames = "registration_id"),
        @UniqueConstraint(name = "uk_health_screening_match", columnNames = "match_id")
})
@Check(constraints = "(registration_id IS NOT NULL AND match_id IS NULL) OR " +
        "(registration_id IS NULL AND match_id IS NOT NULL)")
public class HealthScreening {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "screening_id")
    private Integer screeningId;

    @Column(name = "screening_date", nullable = false)
    private LocalDateTime screeningDate;

    @Column(name = "screening_weight", precision = 5, scale = 2)
    private BigDecimal screeningWeight;

    @Column(name = "blood_pressure", length = 30)
    private String bloodPressure;

    @Column(name = "pulse")
    private Integer pulse;

    @Column(name = "hemoglobin", precision = 5, scale = 2)
    private BigDecimal hemoglobin;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "screening_conclusion", nullable = false, length = 30)
    private ScreeningConclusion screeningConclusion;

    @Column(name = "valid_until")
    private LocalDateTime validUntil;

    @Column(name = "deferral_until")
    private LocalDate deferralUntil;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registration_id",
            foreignKey = @ForeignKey(name = "fk_health_screening_registration"))
    private EventRegistration registration;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "match_id",
            foreignKey = @ForeignKey(name = "fk_health_screening_match"))
    private Match match;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_health_screening_employee"))
    private Employee employee;

    @PrePersist
    @PreUpdate
    protected void validateBeforeWrite() {
        validate();
    }

    public void validate() {
        HealthScreeningPolicy.validateSource(registration != null, match != null, employee != null);
        HealthScreeningPolicy.validateResult(screeningDate, screeningWeight,
                bloodPressure, pulse, hemoglobin, screeningConclusion, validUntil, deferralUntil);
    }

    public boolean isEligibleAt(LocalDateTime at) {
        return HealthScreeningPolicy.isEligibleAt(screeningConclusion, screeningDate, validUntil, at);
    }
}