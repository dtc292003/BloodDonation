package com.example.blooddonation.service;

import com.example.blooddonation.dto.DonationEventResponse;

public interface DonationEventApprovalService {
    DonationEventResponse approveEvent(Integer eventId);
    // Signature tạm cho Controller cũ: từ chối thiếu lý do trả 400.
    DonationEventResponse rejectEvent(Integer eventId);
    DonationEventResponse rejectEvent(Integer eventId, String reason);
}