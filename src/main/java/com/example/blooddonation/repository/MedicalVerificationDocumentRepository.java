package com.example.blooddonation.repository;

import com.example.blooddonation.entity.MedicalVerificationDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MedicalVerificationDocumentRepository
        extends JpaRepository<MedicalVerificationDocument, Integer> {

    List<MedicalVerificationDocument>
    findAllByMedicalUnit_MedicalUnitIdOrderByUploadedAtDescDocumentIdDesc(Integer medicalUnitId);

    Optional<MedicalVerificationDocument> findByFileUrl(String fileUrl);
}