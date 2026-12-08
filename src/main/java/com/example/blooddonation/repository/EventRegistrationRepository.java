package com.example.blooddonation.repository;

import com.example.blooddonation.entity.EventRegistration;
import com.example.blooddonation.enums.EventRegistrationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface EventRegistrationRepository extends JpaRepository<EventRegistration, Integer> {
    // Tìm đăng ký DonorProfile trong sự kiện
    Optional<EventRegistration> findByEvent_EventIdAndDonorProfile_DonorProfileId(
            Integer eventId,
            Integer donorProfileId
    );

    //Đếm số người đăng ký trong sự kiện
    long countByEvent_EventIdAndRegistrationStatusIn(
            Integer eventId,
            Collection<EventRegistrationStatus> statuses
    );

    //Đếm số người đăng ký trong khung giờ
    long countBySlot_SlotIdAndRegistrationStatusIn(
            Integer slotId,
            Collection<EventRegistrationStatus> statuses
    );

    //Lấy lịch sử đăng ký sự kiện của User
    List<EventRegistration> findByDonorProfile_Citizen_User_UserIdOrderByRegisteredAtDesc(
            Integer userId
    );

    List<EventRegistration> findByEvent_EventIdAndRegistrationStatusIn(
            Integer eventId,
            Collection<EventRegistrationStatus> statuses
    );

    List<EventRegistration> findByEvent_EventIdOrderByRegisteredAtDescRegistrationIdDesc(Integer eventId);

    Optional<EventRegistration> findByQrCodeToken(String qrCodeToken);
}