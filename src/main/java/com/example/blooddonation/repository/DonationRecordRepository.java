package com.example.blooddonation.repository;

import com.example.blooddonation.entity.DonationRecord;
import com.example.blooddonation.enums.DonationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DonationRecordRepository extends JpaRepository<DonationRecord, Integer> {

    // Tìm lần hiến theo hồ sơ sàng lọc. Quan hệ 1-1: mỗi hồ sơ sàng lọc chỉ có tối đa một lần hiến.
    Optional<DonationRecord> findByScreening_ScreeningId(Integer screeningId);

    // Lấy các lần hiến của một người hiến theo trạng thái, mới nhất lên đầu.
    // Dùng để kiểm tra khoảng nghỉ (Cooldown) và chặn bắt đầu lần hiến mới khi còn lần IN_PROGRESS.
    // Tên method giữ nguyên chữ ký cũ cho DonationCooldownServiceImpl và các unit test Module 03.
    // Người hiến có thể đến từ hai nguồn (registration hoặc match, chỉ một trong hai có giá trị),
    // nên dùng LEFT JOIN cả hai nhánh để không làm mất dữ liệu.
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

    // Lịch sử hiến máu của một tài khoản USER, mới nhất lên đầu.
    // Đi qua DonorProfile -> Citizen -> User ở cả hai nhánh (registration và match)
    // để lấy đủ lần hiến dù nguồn là sự kiện hay yêu cầu máu.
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

    // Lấy các lần hiến thuộc một cơ sở y tế theo trạng thái, mới nhất lên đầu.
    // Dùng cho hàng đợi xét nghiệm (status = COMPLETED). Gồm cả hai nguồn:
    // - Nhánh registration: cơ sở tổ chức sự kiện (registration -> event -> medicalUnit).
    // - Nhánh match: cơ sở của yêu cầu máu (match -> request -> medicalUnit).
    @Query("""
            select d
            from DonationRecord d
            join d.screening h
            left join h.registration r
            left join r.event e
            left join e.medicalUnit eu
            left join h.match m
            left join m.request b
            left join b.medicalUnit bu
            where (eu.medicalUnitId = :unitId or bu.medicalUnitId = :unitId)
              and d.donationStatus = :status
            order by d.donationDate desc
            """)
    List<DonationRecord> findForUnit(
            @Param("unitId") Integer unitId,
            @Param("status") DonationStatus status
    );
}