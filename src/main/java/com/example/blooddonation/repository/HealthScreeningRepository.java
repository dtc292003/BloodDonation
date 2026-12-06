package com.example.blooddonation.repository;

import com.example.blooddonation.entity.HealthScreening;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface HealthScreeningRepository extends JpaRepository<HealthScreening, Integer> {
    Optional<HealthScreening> findByRegistration_RegistrationId(Integer registrationId);
    Optional<HealthScreening> findByMatch_MatchId(Integer matchId);
    boolean existsByRegistration_RegistrationId(Integer registrationId);
    boolean existsByMatch_MatchId(Integer matchId);
    // Chuyển nhánh registration sang r.donorProfile khi refactor Module 04.
    // LEFT JOIN rõ ràng để không làm mất một trong hai nguồn XOR.
    @Query("""
            select h from HealthScreening h
            left join h.registration r
            left join r.user u
            left join h.match m
            left join m.donorProfile d
            where u.userId = :userId or d.donorProfileId = :donorId
            """)
    List<HealthScreening> findAllForDonor(@Param("userId") Integer userId,
                                          @Param("donorId") Integer donorId);
}