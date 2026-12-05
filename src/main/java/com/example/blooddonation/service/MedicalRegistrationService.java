package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalRegisterRequest;
import com.example.blooddonation.dto.MedicalRegisterResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface MedicalRegistrationService {
    MedicalRegisterResponse registerWithDocument(MedicalRegisterRequest request, MultipartFile document);
    MedicalRegisterResponse registerWithDocuments(MedicalRegisterRequest request, List<MultipartFile> documents);
}