package com.example.blooddonation.dto;

import com.example.blooddonation.enums.DonationType;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;

public record CreateDonationEventRequest(

        @NotNull(message = "Vui lòng chọn địa điểm tổ chức")
        @Positive(message = "LocationID phải lớn hơn 0")
        Integer locationId,

        @NotBlank(message = "Tên sự kiện không được để trống")
        @Size(max = 200, message = "Tên sự kiện tối đa 200 ký tự")
        String eventName,

        String description,

        @NotNull(message = "Vui lòng chọn thời gian bắt đầu")
        @Future(message = "Thời gian bắt đầu phải trong tương lai")
        LocalDateTime startDateTime,

        @NotNull(message = "Vui lòng chọn thời gian kết thúc")
        LocalDateTime endDateTime,

        LocalDateTime registrationOpenAt,

        LocalDateTime registrationCloseAt,

        @NotNull(message = "Vui lòng nhập sức chứa")
        @Positive(message = "Sức chứa phải lớn hơn 0")
        Integer capacity,

        DonationType donationType,

        @Size(max = 500, message = "Banner URL tối đa 500 ký tự")
        String bannerUrl
) {

        public CreateDonationEventRequest(
                Integer locationId,
                String eventName,
                String description,
                LocalDateTime startDateTime,
                LocalDateTime endDateTime,
                LocalDateTime registrationOpenAt,
                LocalDateTime registrationCloseAt,
                Integer capacity
        ) {
                this(locationId, eventName, description, startDateTime, endDateTime,
                        registrationOpenAt, registrationCloseAt, capacity, null, null);
        }
}