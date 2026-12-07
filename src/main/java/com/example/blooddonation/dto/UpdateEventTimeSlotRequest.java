package com.example.blooddonation.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Positive;

import java.time.LocalDateTime;

public record UpdateEventTimeSlotRequest(

        @Positive(message = "Location ID phải lớn hơn 0")
        Integer locationId,

        @Future(message = "Thời gian bắt đầu phải ở tương lai")
        LocalDateTime startAt,

        LocalDateTime endAt,

        @Positive(message = "Sức chứa phải lớn hơn 0")
        Integer capacity
) {
}