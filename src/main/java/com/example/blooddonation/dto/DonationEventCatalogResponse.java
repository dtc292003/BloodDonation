package com.example.blooddonation.dto;

import com.example.blooddonation.enums.*;
import java.time.LocalDateTime;
import java.util.List;

/** Read-only event catalog; never exposes personal information or QR tokens. */
public record DonationEventCatalogResponse(
        Integer eventId, Integer medicalUnitId, String medicalUnitName,
        String eventName, String description, String bannerUrl, DonationType donationType,
        LocalDateTime startDateTime, LocalDateTime endDateTime,
        LocalDateTime registrationDeadline, EventApprovalStatus approvalStatus,
        EventStatus eventStatus, List<SlotOption> slots) {
    public record SlotOption(Integer slotId, Integer locationId, String locationName,
                             String address, LocalDateTime startAt, LocalDateTime endAt,
                             Integer capacity, long remaining, SlotStatus slotStatus) {}
    public record LocationOption(Integer locationId, String locationName, String address) {}
}