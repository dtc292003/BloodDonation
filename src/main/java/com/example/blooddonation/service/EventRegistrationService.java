package com.example.blooddonation.service;

import com.example.blooddonation.dto.CheckInRequest;
import com.example.blooddonation.dto.CreateEventRegistrationRequest;
import com.example.blooddonation.dto.EventRegistrationResponse;
import com.example.blooddonation.dto.ReviewEventRegistrationRequest;

import java.util.List;

public interface EventRegistrationService {
    EventRegistrationResponse register(CreateEventRegistrationRequest request);
    EventRegistrationResponse cancelRegistration(Integer registrationId);
    List<EventRegistrationResponse> getMyRegistrations();
    List<EventRegistrationResponse> getRegistrationsByEvent(Integer eventId);
    EventRegistrationResponse reviewRegistration(Integer registrationId, ReviewEventRegistrationRequest request);
    EventRegistrationResponse checkIn(CheckInRequest request);
}