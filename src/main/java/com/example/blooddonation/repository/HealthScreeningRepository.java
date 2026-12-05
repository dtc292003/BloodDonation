package com.example.blooddonation.repository;

import com.example.blooddonation.entity.HealthScreening;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface HealthScreeningRepository extends JpaRepository<HealthScreening, Integer> {
    Optional<HealthScreening> findByRegistration_RegistrationId(Integer registrationId);
    Optional<HealthScreening> findByMatch_MatchId(Integer matchId);
    boolean existsByRegistration_RegistrationId(Integer registrationId);
    boolean existsByMatch_MatchId(Integer matchId);
}