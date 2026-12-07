package com.example.blooddonation.entity;

import com.example.blooddonation.enums.LocationStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "donation_location")
public class DonationLocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "location_id")
    private Integer locationId;


    @Column(name = "location_name", nullable = false, length = 200)
    private String locationName;

    @Column(name = "address", nullable = false, length = 255)
    private String address;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;


    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "location_status", nullable = false, length = 30)
    private LocationStatus locationStatus = LocationStatus.ACTIVE;
}