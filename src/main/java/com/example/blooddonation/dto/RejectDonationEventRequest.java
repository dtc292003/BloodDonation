package com.example.blooddonation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectDonationEventRequest(
        @NotBlank(message = "Vui lòng nhập lý do từ chối")
        @Size(max = 2000, message = "Lý do tối đa 2000 ký tự")
        String reason
) {}
