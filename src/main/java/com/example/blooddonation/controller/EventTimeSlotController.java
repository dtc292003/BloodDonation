package com.example.blooddonation.controller;

import com.example.blooddonation.dto.CreateEventTimeSlotRequest;
import com.example.blooddonation.dto.EventTimeSlotResponse;
import com.example.blooddonation.dto.UpdateEventTimeSlotRequest;
import com.example.blooddonation.service.EventTimeSlotService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/event-time-slots")
@RequiredArgsConstructor
public class EventTimeSlotController {
    private final EventTimeSlotService slotService;

    //Medical Tạo khung giờ theo sự kiện
    @PostMapping
    public ResponseEntity<EventTimeSlotResponse> createSlot(
            @Valid @RequestBody CreateEventTimeSlotRequest request
            ){
        EventTimeSlotResponse response = slotService.createSlot(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    //Medical Xem danh sách khung giờ theo sự kiện
    @GetMapping("/event/{eventId}")
    public ResponseEntity<List<EventTimeSlotResponse>> getSlotByEvent(
            @PathVariable Integer eventId
    ){
        return ResponseEntity.ok(slotService.getSlotsByEvent(eventId));
    }

    //Medical cập nhật khung giờ
    @PatchMapping("/{slotId}")
    public ResponseEntity<EventTimeSlotResponse> updateSlot(
            @PathVariable Integer slotId,
            @Valid @RequestBody UpdateEventTimeSlotRequest request
    ) {
        return ResponseEntity.ok(
                slotService.updateSlot(slotId, request)
        );
    }


    // MEDICAL đóng khung giờ
    @PatchMapping("/{slotId}/close")
    public ResponseEntity<EventTimeSlotResponse> closeSlot(
            @PathVariable Integer slotId
    ) {
        return ResponseEntity.ok(slotService.closeSlot(slotId));
    }

    // MEDICAL mở lại khung giờ
    @PatchMapping("/{slotId}/open")
    public ResponseEntity<EventTimeSlotResponse> openSlot(
            @PathVariable Integer slotId
    ) {
        return ResponseEntity.ok(slotService.openSlot(slotId));
    }
}
