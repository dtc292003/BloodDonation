package com.example.blooddonation.dto;

import com.example.blooddonation.enums.DonationType;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record UpdateDonationEventRequest(

        @Positive(message = "LocationID phải lớn hơn 0")
        Integer locationId,

        @Size(max = 200, message = "Tên sự kiện tối đa 200 ký tự")
        String eventName,

        String description,

        @Future(message = "Thời gian bắt đầu phải ở tương lai")
        LocalDateTime startDateTime,

        LocalDateTime endDateTime,

        LocalDateTime registrationOpenAt,

        LocalDateTime registrationCloseAt,

        @Positive(message = "Sức chứa phải lớn hơn 0")
        Integer capacity,

        DonationType donationType,

        @Size(max = 500, message = "Banner URL tối đa 500 ký tự")
        String bannerUrl
) {

        public UpdateDonationEventRequest(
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