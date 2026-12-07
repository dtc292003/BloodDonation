package com.example.blooddonation.repository;

import com.example.blooddonation.entity.DonationLocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DonationLocationRepository
        extends JpaRepository<DonationLocation, Integer> {
}