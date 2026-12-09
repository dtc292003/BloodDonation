package com.example.blooddonation.controller;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.service.DonorProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/donor-profiles")
@RequiredArgsConstructor
public class DonorProfileController {
    private final DonorProfileService donorProfileService;

    @PostMapping
    public ResponseEntity<DonorProfileResponse> createDonorProfile(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateDonorProfileRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(donorProfileService.createDonorProfile(actorId(jwt), request));
    }

    @GetMapping("/me")
    public DonorProfileResponse getMyDonorProfile(@AuthenticationPrincipal Jwt jwt) {
        return donorProfileService.getMyDonorProfile(actorId(jwt));
    }

    @PatchMapping("/me")
    public DonorProfileResponse updateDonorProfile(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateDonorProfileRequest request) {
        return donorProfileService.updateDonorProfile(actorId(jwt), request);
    }

    private Integer actorId(Jwt jwt) {
        try {
            String sub = jwt == null ? null : jwt.getSubject();
            int id = Integer.parseInt(sub);
            if (id <= 0 || !Integer.toString(id).equals(sub)) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException ex) {
            throw new AccessDeniedException("Token không hợp lệ");
        }
    }
}