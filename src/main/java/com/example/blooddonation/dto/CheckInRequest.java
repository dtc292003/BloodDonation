package com.example.blooddonation.dto;

import jakarta.validation.constraints.NotBlank;

public record CheckInRequest(
        @NotBlank(message = "Mã QR không đươc để trống")
        String qrCodeToken
) {
}
