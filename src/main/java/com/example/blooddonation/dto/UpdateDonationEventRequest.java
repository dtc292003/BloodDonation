package com.example.blooddonation.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import com.example.blooddonation.enums.DonationType;

public record UpdateDonationEventRequest(
        @Size(max = 200) String eventName,
        String description,
        @Future LocalDateTime startDateTime,
        LocalDateTime endDateTime,
        @Future LocalDateTime registrationDeadline,
        DonationType donationType,
        @Size(max = 500) String bannerUrl
) {}