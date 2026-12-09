package com.example.blooddonation.controller;

import com.example.blooddonation.dto.CreateDonationEventRequest;
import com.example.blooddonation.dto.DonationEventResponse;
import com.example.blooddonation.dto.UpdateDonationEventRequest;
import com.example.blooddonation.service.DonationEventService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/donation_events")
@RequiredArgsConstructor
public class DonationEventController {
    private final DonationEventService donationEventService;

    //Medical tạo sự kiện hiến máu
    @PostMapping
    public ResponseEntity<DonationEventResponse> createEvent(
            @Valid @RequestBody CreateDonationEventRequest request
            ){
        DonationEventResponse response = donationEventService.createEvent(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    //Medical xem thông tin sự kiện của mình
    @GetMapping("/{eventId}")
    public ResponseEntity<DonationEventResponse> getEventbyId(@PathVariable Integer eventId){
        return ResponseEntity.ok(donationEventService.getEventbyId(eventId));
    }

    //Medical xem danh sách sự kiện
    @GetMapping("/my-events")
    public ResponseEntity<List<DonationEventResponse>> getMyEvents(){
        return ResponseEntity.ok(donationEventService.getMyEvents());
    }

    //Cập nhật sự kiện
    @PatchMapping("/{eventId}")
    public ResponseEntity<DonationEventResponse> updateEvent(
            @PathVariable Integer eventId,
            @Valid @RequestBody UpdateDonationEventRequest request
            ){
        return ResponseEntity.ok(donationEventService.updateEvent(eventId,request));
    }

    //Hủy sự kiện
    @PatchMapping("/{eventId}/cancel")
    public ResponseEntity<DonationEventResponse> cancelEvent(
            @PathVariable Integer eventId
    ){
        return ResponseEntity.ok(
                donationEventService.cancelEvent(eventId)
        );
    }
}
