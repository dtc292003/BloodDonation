package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalUnitResponse;
import com.example.blooddonation.dto.MedicalUnitApprovalRequest;
import java.util.List;

public interface MedicalUnitService {
    List<MedicalUnitResponse> getPendingUnits();
    MedicalUnitResponse getById(Integer id);
    MedicalUnitResponse reviewUnit(Integer medicalUnitId, Integer adminId, MedicalUnitApprovalRequest request);
}