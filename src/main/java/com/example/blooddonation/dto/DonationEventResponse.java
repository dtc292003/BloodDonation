package com.example.blooddonation.dto;

import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.EventApprovalStatus;
import com.example.blooddonation.enums.EventStatus;

import java.time.LocalDateTime;

public record DonationEventResponse(

        Integer eventId,

        Integer medicalUnitId,

        Integer locationId,

        Integer createdByUserId,

        String eventName,

        String description,

        LocalDateTime startDateTime,

        LocalDateTime endDateTime,

        LocalDateTime registrationOpenAt,

        LocalDateTime registrationCloseAt,

        Integer capacity,

        EventApprovalStatus approvalStatus,

        EventStatus eventStatus,

        LocalDateTime createdAt,

        LocalDateTime updatedAt,

        Integer createdByEmployeeId,

        Integer reviewedByEmployeeId,

        LocalDateTime reviewedAt,

        String reviewReason,

        DonationType donationType,

        String bannerUrl
) {

    public DonationEventResponse(
            Integer eventId,
            Integer medicalUnitId,
            Integer locationId,
            Integer createdByUserId,
            String eventName,
            String description,
            LocalDateTime startDateTime,
            LocalDateTime endDateTime,
            LocalDateTime registrationOpenAt,
            LocalDateTime registrationCloseAt,
            Integer capacity,
            EventApprovalStatus approvalStatus,
            EventStatus eventStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        this(eventId, medicalUnitId, locationId, createdByUserId, eventName, description,
                startDateTime, endDateTime, registrationOpenAt, registrationCloseAt,
                capacity, approvalStatus, eventStatus, createdAt, updatedAt,
                null, null, null, null, null, null);
    }
}