package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalVerificationDocumentResponse;
import com.example.blooddonation.entity.MedicalUnit;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;
import java.util.UUID;

public interface MedicalVerificationDocumentService {
    void save(MedicalUnit unit, MultipartFile file);
    List<MedicalVerificationDocumentResponse> getByMedicalUnit(Integer medicalUnitId);
    DownloadedDocument download(UUID key);

    record DownloadedDocument(String fileName, byte[] bytes) {}
}