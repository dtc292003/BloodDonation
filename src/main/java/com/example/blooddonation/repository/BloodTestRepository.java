package com.example.blooddonation.repository;

import com.example.blooddonation.entity.BloodTest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BloodTestRepository extends JpaRepository<BloodTest, Integer> {

    List<BloodTest> findByDonation_DonationIdOrderByTestDateDesc(Integer donationId);

    List<BloodTest> findByDonation_DonationIdAndPublishedAtIsNotNullOrderByTestDateDesc(Integer donationId);
}