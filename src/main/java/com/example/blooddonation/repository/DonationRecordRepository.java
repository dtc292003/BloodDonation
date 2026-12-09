package com.example.blooddonation.repository;

import com.example.blooddonation.entity.DonationRecord;
import com.example.blooddonation.enums.DonationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DonationRecordRepository extends JpaRepository<DonationRecord, Integer> {

    Optional<DonationRecord> findByScreening_ScreeningId(Integer screeningId);

    @Query("""
            select d
            from DonationRecord d
            join d.screening h
            left join h.registration r
            left join r.donorProfile rd
            left join h.match m
            left join m.donorProfile md
            where (rd.donorProfileId = :donorId or md.donorProfileId = :donorId)
              and d.donationStatus = :status
            order by d.donationDate desc
            """)
    List<DonationRecord> findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(
            @Param("donorId") Integer donorId,
            @Param("status") DonationStatus status
    );

    @Query("""
            select d
            from DonationRecord d
            join d.screening h
            left join h.registration r
            left join r.donorProfile rd
            left join rd.citizen rc
            left join rc.user ru
            left join h.match m
            left join m.donorProfile md
            left join md.citizen mc
            left join mc.user mu
            where ru.userId = :userId or mu.userId = :userId
            order by d.donationDate desc
            """)
    List<DonationRecord> findHistory(@Param("userId") Integer userId);

    @Query("""
            select d
            from DonationRecord d
            join d.screening h
            join h.registration r
            join r.event e
            where e.medicalUnit.medicalUnitId = :unitId
              and d.donationStatus = :status
            order by d.donationDate desc
            """)
    List<DonationRecord> findForUnit(
            @Param("unitId") Integer unitId,
            @Param("status") DonationStatus status
    );
}