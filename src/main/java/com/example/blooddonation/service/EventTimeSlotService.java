package com.example.blooddonation.service;

import com.example.blooddonation.dto.CreateEventTimeSlotRequest;
import com.example.blooddonation.dto.EventTimeSlotResponse;
import com.example.blooddonation.dto.UpdateEventTimeSlotRequest;

import java.util.List;

public interface EventTimeSlotService {

    EventTimeSlotResponse createSlot(CreateEventTimeSlotRequest request);

    List<EventTimeSlotResponse> getSlotsByEvent(Integer eventId);

    EventTimeSlotResponse updateSlot(Integer slotId, UpdateEventTimeSlotRequest request);

    EventTimeSlotResponse closeSlot(Integer slotId);

    EventTimeSlotResponse openSlot(Integer slotId);
}