package com.example.blooddonation.repository;

import com.example.blooddonation.entity.EventTimeSlot;
import com.example.blooddonation.enums.EventApprovalStatus;
import com.example.blooddonation.enums.EventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface EventTimeSlotRepository
        extends JpaRepository<EventTimeSlot, Integer> {

    // 1. Tìm khung giờ thuộc một sự kiện cụ thể
    Optional<EventTimeSlot> findBySlotIdAndEvent_EventId(
            Integer slotId,
            Integer eventId
    );

    // 2. Lấy danh sách khung giờ của sự kiện, sắp xếp theo thời gian bắt đầu tăng dần
    List<EventTimeSlot> findByEvent_EventIdOrderByStartAtAsc(
            Integer eventId
    );

    // 3. Lấy các khung giờ đang "giữ lịch" tại một địa điểm trong khoảng thời gian
    // CLOSED vẫn giữ lịch; chỉ hủy hoặc từ chối sự kiện mới giải phóng.
    @Query("""
            select s from EventTimeSlot s join fetch s.event e
            where s.location.locationId = :locationId
              and s.startAt < :dayEnd and s.endAt > :dayStart
              and e.approvalStatus in :holdingStatuses
              and e.eventStatus <> :cancelled
            """)
    List<EventTimeSlot> findHeldSlots(
            @Param("locationId") Integer locationId,
            @Param("dayStart") LocalDateTime dayStart,
            @Param("dayEnd") LocalDateTime dayEnd,
            @Param("holdingStatuses") Collection<EventApprovalStatus> holdingStatuses,
            @Param("cancelled") EventStatus cancelled
    );
}