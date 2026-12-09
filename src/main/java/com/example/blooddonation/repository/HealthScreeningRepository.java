package com.example.blooddonation.repository;

import com.example.blooddonation.entity.EventRegistration;
import com.example.blooddonation.entity.HealthScreening;
import com.example.blooddonation.enums.EventRegistrationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface HealthScreeningRepository extends JpaRepository<HealthScreening, Integer> {

    Optional<HealthScreening> findByRegistration_RegistrationId(Integer registrationId);

    Optional<HealthScreening> findByMatch_MatchId(Integer matchId);

    boolean existsByRegistration_RegistrationId(Integer registrationId);

    boolean existsByMatch_MatchId(Integer matchId);

    @Query("""
            select h
            from HealthScreening h
            left join h.registration r
            left join r.donorProfile rd
            left join rd.citizen c
            left join c.user u
            left join h.match m
            left join m.donorProfile d
            where (rd.donorProfileId = :donorId and u.userId = :userId)
               or d.donorProfileId = :donorId
            """)
    List<HealthScreening> findAllForDonor(
            @Param("userId") Integer userId,
            @Param("donorId") Integer donorId
    );

    @Query("""
            select r
            from EventRegistration r
            join r.event e
            where e.medicalUnit.medicalUnitId = :unitId
              and r.registrationStatus = :status
            order by r.checkedInAt desc
            """)
    List<EventRegistration> findRegistrationsForUnit(
            @Param("unitId") Integer unitId,
            @Param("status") EventRegistrationStatus status
    );

    @Query("""
            select h
            from HealthScreening h
            join h.registration r
            join r.event e
            where e.medicalUnit.medicalUnitId = :unitId
            order by h.screeningDate desc
            """)
    List<HealthScreening> findForUnit(@Param("unitId") Integer unitId);
}