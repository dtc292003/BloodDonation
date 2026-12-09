package com.example.blooddonation.controller;

import com.example.blooddonation.dto.MedicalWorkflowDtos.*;
import com.example.blooddonation.service.MedicalWorkflowService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MedicalWorkflowController {

    private final MedicalWorkflowService service;

    // ======================= SCREENING =======================

    @GetMapping("/health-screenings/queue")
    public List<RegistrationQueueItem> screeningQueue(@AuthenticationPrincipal Jwt jwt) {
        return service.screeningQueue(actor(jwt));
    }

    @PostMapping("/health-screenings")
    @ResponseStatus(HttpStatus.CREATED)
    public ScreeningView screen(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ScreeningRequest request
    ) {
        return service.screen(actor(jwt), request);
    }

    // ======================= DONATION =======================

    @GetMapping("/donation-records/queue")
    public List<DonationQueueItem> donationQueue(@AuthenticationPrincipal Jwt jwt) {
        return service.donationQueue(actor(jwt));
    }

    @PostMapping("/donation-records")
    @ResponseStatus(HttpStatus.CREATED)
    public DonationView start(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody StartDonationRequest request
    ) {
        return service.start(actor(jwt), request);
    }

    @PatchMapping("/donation-records/{donationId}/finish")
    public DonationView finish(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer donationId,
            @Valid @RequestBody FinishDonationRequest request
    ) {
        return service.finish(actor(jwt), donationId, request);
    }

    // ======================= BLOOD TEST =======================

    @GetMapping("/blood-tests/queue")
    public List<TestQueueItem> testQueue(@AuthenticationPrincipal Jwt jwt) {
        return service.testQueue(actor(jwt));
    }

    @PostMapping("/blood-tests/donations/{donationId}")
    @ResponseStatus(HttpStatus.CREATED)
    public BloodTestView recordTest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer donationId,
            @Valid @RequestBody BloodTestRequest request
    ) {
        return service.recordTest(actor(jwt), donationId, request);
    }

    @PutMapping("/blood-tests/{testId}")
    public BloodTestView updateTest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer testId,
            @Valid @RequestBody BloodTestRequest request
    ) {
        return service.updateTest(actor(jwt), testId, request);
    }

    @PatchMapping("/blood-tests/{testId}/publish")
    public BloodTestView publishTest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer testId
    ) {
        return service.publishTest(actor(jwt), testId);
    }

    // ======================= DONOR (USER) =======================

    @GetMapping("/donation-records/me")
    public List<DonationView> myDonations(@AuthenticationPrincipal Jwt jwt) {
        return service.myDonations(actor(jwt));
    }

    @GetMapping("/blood-tests/me")
    public List<BloodTestView> myBloodTests(@AuthenticationPrincipal Jwt jwt) {
        return service.myBloodTests(actor(jwt));
    }

    // ======================= UTIL =======================

    private Integer actor(Jwt jwt) {
        try {
            String subject = jwt == null ? null : jwt.getSubject();
            int id = Integer.parseInt(subject);
            if (id <= 0 || !Integer.toString(id).equals(subject)) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Token không hợp lệ");
        }
    }
}