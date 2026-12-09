package com.example.blooddonation.repository;

import com.example.blooddonation.entity.BloodRequest;
import com.example.blooddonation.enums.BloodRequestStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface BloodRequestRepository extends JpaRepository<BloodRequest, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from BloodRequest r where r.requestId = :id")
    Optional<BloodRequest> findByIdForUpdate(@Param("id") Integer id);

    List<BloodRequest> findByCitizen_CitizenIdOrderByCreatedAtDesc(Integer id);

    List<BloodRequest> findByMedicalUnit_MedicalUnitIdOrderByCreatedAtDesc(Integer id);

    List<BloodRequest> findByRequestStatusAndNeededTimeAfterOrderByNeededTimeAsc(
            BloodRequestStatus status,
            LocalDateTime now
    );
}