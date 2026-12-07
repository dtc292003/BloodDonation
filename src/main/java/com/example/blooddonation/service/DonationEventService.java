package com.example.blooddonation.service;

import com.example.blooddonation.dto.CreateDonationEventRequest;
import com.example.blooddonation.dto.DonationEventResponse;
import com.example.blooddonation.dto.UpdateDonationEventRequest;

import java.util.List;

public interface DonationEventService {

    DonationEventResponse createEvent(CreateDonationEventRequest request);

    DonationEventResponse getEventbyId(Integer eventId);

    List<DonationEventResponse> getMyEvents();

    DonationEventResponse updateEvent(Integer eventId, UpdateDonationEventRequest request);

    DonationEventResponse cancelEvent(Integer eventId);
}