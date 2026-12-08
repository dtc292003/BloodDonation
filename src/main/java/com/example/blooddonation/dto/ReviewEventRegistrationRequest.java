package com.example.blooddonation.dto;

import com.example.blooddonation.enums.EventRegistrationReviewDecision;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewEventRegistrationRequest(
        @NotNull(message = "Vui lòng chọn quyết định xét duyệt")
        EventRegistrationReviewDecision decision,
        @Size(max = 2000, message = "Lý do tối đa 2000 ký tự")
        String reason
) {}