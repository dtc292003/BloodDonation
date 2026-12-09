package com.example.blooddonation.repository;

import com.example.blooddonation.entity.Match;
import com.example.blooddonation.enums.MatchStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MatchRepository extends JpaRepository<Match, Integer> {

    // Lấy các match của một yêu cầu máu, mới nhất lên đầu.
    List<Match> findByRequest_RequestIdOrderByMatchDateDesc(Integer id);

    // Lấy lịch sử match của một người hiến theo userId (đi qua DonorProfile -> Citizen -> User), mới nhất lên đầu.
    List<Match> findByDonorProfile_Citizen_User_UserIdOrderByMatchDateDesc(Integer userId);

    // Đếm số match của một yêu cầu có trạng thái nằm trong danh sách.
    // Dùng để biết yêu cầu đã đủ người hiến (required_donors) hay chưa.
    long countByRequest_RequestIdAndMatchStatusIn(
            Integer id,
            Collection<MatchStatus> statuses
    );

    // Kiểm tra người hiến đã có match "còn hiệu lực" với yêu cầu này chưa.
    // Dùng để chặn ghép trùng cùng một người vào cùng một yêu cầu.
    boolean existsByRequest_RequestIdAndDonorProfile_DonorProfileIdAndMatchStatusIn(
            Integer requestId,
            Integer donorId,
            Collection<MatchStatus> statuses
    );

    // Lấy các match thuộc một cơ sở y tế theo trạng thái (qua blood_request.medicalUnit),
    // mới nhất lên đầu. Dùng cho màn hình hàng đợi của nhân viên.
    @Query("""
            select m
            from BloodMatch m
            join m.request r
            where r.medicalUnit.medicalUnitId = :unitId
              and m.matchStatus = :status
            order by m.matchDate desc
            """)
    List<Match> findForUnit(
            @Param("unitId") Integer unitId,
            @Param("status") MatchStatus status
    );
}