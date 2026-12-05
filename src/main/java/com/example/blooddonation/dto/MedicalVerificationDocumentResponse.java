package com.example.blooddonation.dto;

import com.example.blooddonation.entity.MedicalVerificationDocument;

import java.time.LocalDateTime;

public record MedicalVerificationDocumentResponse(
        Integer documentId,
        String documentType,
        String fileName,
        String fileUrl,
        LocalDateTime uploadedAt,
        Integer medicalUnitId
) {

    public static MedicalVerificationDocumentResponse from(MedicalVerificationDocument d) {
        return new MedicalVerificationDocumentResponse(
                d.getDocumentId(),
                d.getDocumentType(),
                d.getFileName(),
                d.getFileUrl(),
                d.getUploadedAt(),
                d.getMedicalUnit().getMedicalUnitId()
        );
    }
}