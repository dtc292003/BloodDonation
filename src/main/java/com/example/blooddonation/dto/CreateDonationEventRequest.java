package com.example.blooddonation.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import com.example.blooddonation.enums.DonationType;

public record CreateDonationEventRequest(
        @NotBlank @Size(max = 200) String eventName,
        String description,
        @NotNull @Future LocalDateTime startDateTime,
        @NotNull LocalDateTime endDateTime,
        @NotNull @Future LocalDateTime registrationDeadline,
        @NotNull DonationType donationType,
        @Size(max = 500) String bannerUrl
) {}