package com.example.blooddonation.service;

import com.example.blooddonation.dto.CheckInRequest;
import com.example.blooddonation.dto.CreateEventRegistrationRequest;
import com.example.blooddonation.dto.EventRegistrationResponse;

import java.util.List;

public interface EventRegistrationService {

    EventRegistrationResponse register(CreateEventRegistrationRequest request);

    EventRegistrationResponse cancelRegistration(Integer registrationId);

    List<EventRegistrationResponse> getMyRegistrations();

    EventRegistrationResponse checkIn(CheckInRequest request);
}