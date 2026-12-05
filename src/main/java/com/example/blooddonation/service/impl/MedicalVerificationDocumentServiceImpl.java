package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.MedicalVerificationDocumentResponse;
import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.entity.MedicalVerificationDocument;
import com.example.blooddonation.repository.MedicalUnitRepository;
import com.example.blooddonation.repository.MedicalVerificationDocumentRepository;
import com.example.blooddonation.service.MedicalVerificationDocumentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class MedicalVerificationDocumentServiceImpl implements MedicalVerificationDocumentService {

    private static final Logger log =
            LoggerFactory.getLogger(MedicalVerificationDocumentServiceImpl.class);

    private static final long MAX_SIZE = 5L * 1024 * 1024;
    private static final String URL_PREFIX = "/api/medical-units/documents/";

    private final MedicalVerificationDocumentRepository documentRepo;
    private final MedicalUnitRepository medicalUnitRepo;
    private final Path storageRoot;

    public MedicalVerificationDocumentServiceImpl(
            MedicalVerificationDocumentRepository documentRepo,
            MedicalUnitRepository medicalUnitRepo,
            @Value("${blooddonation.documents.storage-dir:./private-storage/medical-documents}")
            String storageDir
    ) {
        this.documentRepo = documentRepo;
        this.medicalUnitRepo = medicalUnitRepo;
        this.storageRoot = Path.of(storageDir).toAbsolutePath().normalize();
    }

    // ===== Public API =====

    @Override
    @Transactional
    public void save(MedicalUnit unit, MultipartFile file) {
        if (unit == null || unit.getMedicalUnitId() == null) {
            throw new IllegalArgumentException("Đơn vị y tế chưa được lưu");
        }
        if (file == null || file.isEmpty()) {
            throw badRequest("Vui lòng tải giấy tờ xác minh");
        }
        if (file.getSize() > MAX_SIZE) {
            throw badRequest("Tài liệu không được vượt quá 5 MB");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không đọc được tài liệu", ex);
        }
        if (bytes.length == 0 || bytes.length > MAX_SIZE) {
            throw badRequest("Dung lượng tài liệu không hợp lệ");
        }

        String contentType = detectContentType(bytes);
        if (contentType == null) {
            throw badRequest("Chỉ hỗ trợ PDF, JPG hoặc PNG");
        }
        String fileName = safeFileName(file.getOriginalFilename(), contentType);

        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Lưu tài liệu phải nằm trong transaction");
        }

        UUID key = UUID.randomUUID();
        Path path = storageRoot.resolve(key.toString());

        try {
            Files.createDirectories(storageRoot);
            Files.createFile(path); // CREATE_NEW: không ghi đè file đã tồn tại.
        } catch (IOException ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Không thể lưu tài liệu", ex);
        }

        try {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        deleteAfterRollback(path);
                    } else if (status == STATUS_UNKNOWN) {
                        log.warn("Transaction tài liệu không rõ kết quả; cần đối soát key={}", key);
                    }
                }
            });
        } catch (RuntimeException ex) {
            deleteAfterRollback(path);
            throw ex;
        }

        try {
            Files.write(path, bytes, StandardOpenOption.WRITE);
        } catch (IOException ex) {
            // RuntimeException làm rollback transaction, callback dọn file đã tạo.
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Không thể ghi tài liệu", ex);
        }

        MedicalVerificationDocument document = new MedicalVerificationDocument();
        document.setMedicalUnit(unit);
        document.setDocumentType("VERIFICATION_DOCUMENT");
        document.setFileName(fileName);
        document.setFileUrl(fileUrl(key));
        document.setUploadedAt(LocalDateTime.now());
        documentRepo.save(document);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MedicalVerificationDocumentResponse> getByMedicalUnit(Integer medicalUnitId) {
        if (!medicalUnitRepo.existsById(medicalUnitId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn vị y tế");
        }
        return documentRepo
                .findAllByMedicalUnit_MedicalUnitIdOrderByUploadedAtDescDocumentIdDesc(medicalUnitId)
                .stream()
                .map(MedicalVerificationDocumentResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public DownloadedDocument download(UUID key) {
        MedicalVerificationDocument d = documentRepo.findByFileUrl(fileUrl(key))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy tài liệu"));

        // key là UUID, không dùng filename do client cung cấp.
        Path path = storageRoot.resolve(key.toString());

        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Tệp tài liệu không tồn tại");
            }

            long size = Files.size(path);
            if (size <= 0 || size > MAX_SIZE) {
                throw new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR, "Tệp tài liệu không hợp lệ");
            }

            // File đã lưu được bảo vệ khỏi sửa bởi tiến trình không tin cậy bằng quyền thư mục.
            byte[] bytes = Files.readAllBytes(path);
            String contentType = detectContentType(bytes);
            if (bytes.length == 0 || bytes.length > MAX_SIZE || contentType == null) {
                throw new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR, "Tệp tài liệu không hợp lệ");
            }

            return new DownloadedDocument(safeFileName(d.getFileName(), contentType), bytes);
        } catch (IOException ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Không thể đọc tài liệu", ex);
        }
    }

    private static String fileUrl(UUID key) {
        return URL_PREFIX + key + "/file";
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private void deleteAfterRollback(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.warn("Không dọn được tệp sau rollback: {}", path.getFileName(), ex);
        }
    }

    private String safeFileName(String original, String contentType) {
        String extension = switch (contentType) {
            case "application/pdf" -> ".pdf";
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            default -> throw badRequest("Định dạng không hợp lệ");
        };

        String name = original == null ? "document" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);

        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }

        name = name.replaceAll("[^\\p{L}\\p{N} _-]", "_").trim();
        if (name.isBlank()) {
            name = "document";
        }

        if (name.length() > 200) {
            int end = 200;
            if (Character.isHighSurrogate(name.charAt(end - 1))) {
                end--;
            }
            name = name.substring(0, end);
        }

        return name + extension;
    }

    private String detectContentType(byte[] b) {
        if (b.length >= 5
                && b[0] == '%'
                && b[1] == 'P'
                && b[2] == 'D'
                && b[3] == 'F'
                && b[4] == '-') {
            return "application/pdf";
        }

        if (b.length >= 3
                && (b[0] & 0xFF) == 0xFF
                && (b[1] & 0xFF) == 0xD8
                && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }

        int[] png = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        if (b.length >= png.length) {
            boolean valid = true;
            for (int i = 0; i < png.length; i++) {
                if ((b[i] & 0xFF) != png[i]) {
                    valid = false;
                    break;
                }
            }
            if (valid) {
                return "image/png";
            }
        }

        return null;
    }
}