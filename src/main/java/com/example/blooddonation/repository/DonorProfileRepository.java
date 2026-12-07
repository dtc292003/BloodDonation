package com.example.blooddonation.repository;

import com.example.blooddonation.entity.DonorProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DonorProfileRepository extends JpaRepository<DonorProfile, Integer> {

    Optional<DonorProfile> findByCitizen_CitizenId(Integer citizenId);

    boolean existsByCitizen_CitizenId(Integer citizenId);
}