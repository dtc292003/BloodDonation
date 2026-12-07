package com.example.blooddonation.repository;

import com.example.blooddonation.entity.DonationLocation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DonationLocationRepository
        extends JpaRepository<DonationLocation, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from DonationLocation l where l.locationId = :locationId")
    Optional<DonationLocation> findByIdForUpdate(@Param("locationId") Integer locationId);
}