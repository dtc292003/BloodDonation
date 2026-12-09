package com.example.blooddonation.controller;

import com.example.blooddonation.dto.DonationEventCatalogResponse;
import com.example.blooddonation.dto.DonationEventCatalogResponse.LocationOption;
import com.example.blooddonation.service.DonationEventCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class DonationEventCatalogController {
    private final DonationEventCatalogService catalogService;

    @GetMapping("/donation_events/available")
    public List<DonationEventCatalogResponse> listAvailable() { return catalogService.listAvailable(); }

    @GetMapping("/donation_events/available/{eventId}")
    public DonationEventCatalogResponse getAvailable(@PathVariable Integer eventId) {
        return catalogService.getAvailable(eventId);
    }

    @GetMapping("/admin/donation-events/pending")
    public List<DonationEventCatalogResponse> listPending() { return catalogService.listPending(); }

    @GetMapping("/donation-locations")
    public List<LocationOption> listLocations() { return catalogService.listLocations(); }
}