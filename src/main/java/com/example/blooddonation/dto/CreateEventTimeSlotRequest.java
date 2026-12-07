package com.example.blooddonation.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDateTime;

public record CreateEventTimeSlotRequest(

        @NotNull(message = "Vui lòng chọn sự kiện")
        @Positive(message = "Event ID phải lớn hơn 0")
        Integer eventId,

        @NotNull(message = "Vui lòng chọn địa điểm")
        @Positive(message = "Location ID phải lớn hơn 0")
        Integer locationId,

        @NotNull(message = "Vui lòng nhập thời gian bắt đầu")
        @Future(message = "Thời gian bắt đầu phải ở tương lai")
        LocalDateTime startAt,

        @NotNull(message = "Vui lòng nhập thời gian kết thúc")
        LocalDateTime endAt,

        @NotNull(message = "Vui lòng nhập sức chứa")
        @Positive(message = "Sức chứa phải lớn hơn 0")
        Integer capacity
) {
}