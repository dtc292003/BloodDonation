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

    // Tìm hồ sơ sàng lọc theo đăng ký sự kiện (nhánh registration).
    Optional<HealthScreening> findByRegistration_RegistrationId(Integer registrationId);

    // Tìm hồ sơ sàng lọc theo match (nhánh match, Module 06).
    Optional<HealthScreening> findByMatch_MatchId(Integer matchId);

    // Kiểm tra một đăng ký đã có hồ sơ sàng lọc chưa, để chặn sàng lọc trùng.
    boolean existsByRegistration_RegistrationId(Integer registrationId);

    // Kiểm tra một match đã có hồ sơ sàng lọc chưa, để chặn sàng lọc trùng.
    boolean existsByMatch_MatchId(Integer matchId);

    // Lấy mọi hồ sơ sàng lọc của một người hiến, dùng cho tính khoảng nghỉ (Cooldown).
    // Registration và Match đều liên kết tới DonorProfile; dùng LEFT JOIN cả hai nhánh
    // để không làm mất nguồn nào (mỗi hồ sơ chỉ thuộc một trong hai nguồn).
    // - Nhánh registration: đi qua DonorProfile -> Citizen -> User và kiểm tra thêm userId.
    // - Nhánh match: khớp trực tiếp theo donorProfileId.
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

    // Hàng đợi sàng lọc nhánh đăng ký: các đăng ký có trạng thái cho trước (ví dụ CHECKED_IN)
    // thuộc sự kiện của cơ sở y tế, người check-in gần nhất lên đầu.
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

    // Lấy mọi hồ sơ sàng lọc thuộc một cơ sở y tế, mới nhất lên đầu. Gồm cả hai nguồn:
    // - Nhánh registration: cơ sở tổ chức sự kiện (registration -> event -> medicalUnit).
    // - Nhánh match: cơ sở của yêu cầu máu (match -> request -> medicalUnit).
    // Dùng LEFT JOIN và điều kiện OR để một hồ sơ thuộc nhánh nào cũng không bị loại.
    @Query("""
            select h
            from HealthScreening h
            left join h.registration r
            left join r.event e
            left join e.medicalUnit eu
            left join h.match m
            left join m.request b
            left join b.medicalUnit bu
            where eu.medicalUnitId = :unitId or bu.medicalUnitId = :unitId
            order by h.screeningDate desc
            """)
    List<HealthScreening> findForUnit(@Param("unitId") Integer unitId);
}