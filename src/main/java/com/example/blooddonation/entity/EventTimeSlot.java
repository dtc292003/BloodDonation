package com.example.blooddonation.entity;

import com.example.blooddonation.enums.SlotStatus;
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
@Entity
@Table(
        name = "event_time_slot",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_event_time_slot_event_slot",
                        columnNames = {"event_id", "slot_id"}
                )
        },
        indexes = {
                @Index(name = "idx_event_time_slot_event_id", columnList = "event_id"),
                @Index(name = "idx_event_time_slot_location_start", columnList = "location_id,start_at")
        }
)
public class EventTimeSlot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "slot_id")
    private Integer slotId;

    @Column(name = "start_at", nullable = false)
    private LocalDateTime startAt;

    @Column(name = "end_at", nullable = false)
    private LocalDateTime endAt;

    @Column(name = "capacity", nullable = false)
    private Integer capacity;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "slot_status", nullable = false, length = 30)
    private SlotStatus slotStatus = SlotStatus.OPEN;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;


    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "event_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_event_time_slot_event")
    )
    private DonationEvent event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "location_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_event_time_slot_location")
    )
    private DonationLocation location;

    @Deprecated
    public Integer getMaxParticipants() {
        return capacity;
    }

    @Deprecated
    public void setMaxParticipants(Integer value) {
        this.capacity = value;
    }


    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
    }
}