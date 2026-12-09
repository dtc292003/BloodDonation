package com.example.blooddonation.controller;

import com.example.blooddonation.dto.DonationEventResponse;
import com.example.blooddonation.dto.RejectDonationEventRequest;
import jakarta.validation.Valid;
import com.example.blooddonation.service.DonationEventApprovalService;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/donation-events")
@RequiredArgsConstructor
public class DonationEventApprovalController {

    private final DonationEventApprovalService approvalService;

    // ADMIN phê duyệt sự kiện
    @PatchMapping("/{eventId}/approve")
    public ResponseEntity<DonationEventResponse> approveEvent(
            @PathVariable Integer eventId
    ) {
        return ResponseEntity.ok(
                approvalService.approveEvent(eventId)
        );
    }

    // ADMIN từ chối sự kiện
    @PatchMapping("/{eventId}/reject")
    public ResponseEntity<DonationEventResponse> rejectEvent(
            @PathVariable Integer eventId,
            @Valid @RequestBody RejectDonationEventRequest request
    ) {
        return ResponseEntity.ok(
                approvalService.rejectEvent(eventId, request.reason())
        );
    }
}
