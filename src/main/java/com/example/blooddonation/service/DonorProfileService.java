package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;

public interface DonorProfileService {
    DonorProfileResponse createDonorProfile(Integer userId, CreateDonorProfileRequest request);
    DonorProfileResponse getMyDonorProfile(Integer userId);
    DonorProfileResponse updateDonorProfile(Integer userId, UpdateDonorProfileRequest request);
}