package com.example.blooddonation.repository;

import com.example.blooddonation.entity.Citizen;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CitizenRepository
        extends JpaRepository<Citizen, Integer> {

    Optional<Citizen> findByUser_UserId(Integer userId);

    boolean existsByUser_UserId(Integer userId);
}