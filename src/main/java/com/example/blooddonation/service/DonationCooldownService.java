package com.example.blooddonation.service;

import com.example.blooddonation.entity.DonorProfile;
import com.example.blooddonation.enums.DonationType;
import java.time.LocalDateTime;

public interface DonationCooldownService {
    // Giữ chữ ký và record cũ để EventRegistrationService vẫn biên dịch.
    CooldownResult checkCooldown(Integer donorProfileId);

    // Chỉ đánh giá, không ghi DB. Hỗ trợ donor mới chưa có ID.
    DonationCooldownPolicy.Assessment assess(DonorProfile donor);

    // Chỉ gọi trong transaction ghi, đã khóa USER sở hữu; caller save/flush.
    void refreshOfficialStatus(DonorProfile donor);

    record CooldownResult(boolean meetsMinimumInterval,
                          boolean requiresMedicalReview,
                          LocalDateTime lastDonationAt,
                          DonationType lastDonationType,
                          LocalDateTime nextAllowedAt,
                          String message) {}
}