package com.example.blooddonation.service;

import com.example.blooddonation.dto.DonationEventCatalogResponse;
import com.example.blooddonation.dto.DonationEventCatalogResponse.LocationOption;
import java.util.List;

public interface DonationEventCatalogService {
    List<DonationEventCatalogResponse> listAvailable();
    DonationEventCatalogResponse getAvailable(Integer eventId);
    List<DonationEventCatalogResponse> listPending();
    List<LocationOption> listLocations();
}