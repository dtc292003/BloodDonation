package com.example.blooddonation.dto;

import com.example.blooddonation.enums.SlotStatus;

import java.time.LocalDateTime;

public record EventTimeSlotResponse(

        Integer slotId,

        Integer eventId,

        Integer locationId,

        String locationName,

        String locationAddress,

        LocalDateTime startAt,

        LocalDateTime endAt,

        Integer capacity,

        SlotStatus slotStatus,

        LocalDateTime createdAt
) {
}