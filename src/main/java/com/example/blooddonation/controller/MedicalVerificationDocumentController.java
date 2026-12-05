package com.example.blooddonation.controller;

import com.example.blooddonation.dto.MedicalVerificationDocumentResponse;
import com.example.blooddonation.service.MedicalVerificationDocumentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/medical-units")
@RequiredArgsConstructor
public class MedicalVerificationDocumentController {

    private final MedicalVerificationDocumentService documentService;

    //Lấy danh sách giấy tờ của một đơn vị y tế
    @GetMapping("/{medicalUnitId}/documents")
    public ResponseEntity<List<MedicalVerificationDocumentResponse>> getDocuments(
            @PathVariable("medicalUnitId") Integer medicalUnitId
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.getByMedicalUnit(medicalUnitId));
    }

    // Tải file giấy tờ
    @GetMapping("/documents/{key}/file")
    public ResponseEntity<byte[]> download(@PathVariable("key") UUID key) {
        var file = documentService.download(key);

        String contentDisposition = ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build()
                .toString();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.bytes().length)
                .body(file.bytes());
    }
}