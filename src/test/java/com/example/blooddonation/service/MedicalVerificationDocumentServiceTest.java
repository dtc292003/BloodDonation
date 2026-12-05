package com.example.blooddonation.service;

import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.entity.MedicalVerificationDocument;
import com.example.blooddonation.repository.MedicalUnitRepository;
import com.example.blooddonation.repository.MedicalVerificationDocumentRepository;
import com.example.blooddonation.service.impl.MedicalVerificationDocumentServiceImpl;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MedicalVerificationDocumentServiceTest {
    @TempDir Path dir;
    private MedicalVerificationDocumentRepository repo;
    private MedicalUnitRepository units;
    private MedicalVerificationDocumentServiceImpl service;
    private MedicalUnit unit;
    private static final byte[] PDF = "%PDF-1.7 test".getBytes(StandardCharsets.UTF_8);

    @BeforeEach void setup() {
        repo = mock(MedicalVerificationDocumentRepository.class);
        units = mock(MedicalUnitRepository.class);
        service = new MedicalVerificationDocumentServiceImpl(repo, units, dir.toString());
        unit = new MedicalUnit(); unit.setMedicalUnitId(21);
    }
    @AfterEach void clearTx() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) finishTx(TransactionSynchronization.STATUS_ROLLED_BACK);
    }
    private void beginTx() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }
    private void finishTx(int status) {
        try {
            for (var sync : TransactionSynchronizationManager.getSynchronizations()) sync.afterCompletion(status);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
    private MockMultipartFile pdf(String name) {
        return new MockMultipartFile("document", name, "text/plain", PDF);
    }
    private MedicalVerificationDocument capture() {
        var c = ArgumentCaptor.forClass(MedicalVerificationDocument.class);
        verify(repo).save(c.capture()); return c.getValue();
    }
    private UUID key(MedicalVerificationDocument d) {
        String[] parts = d.getFileUrl().split("/");
        return UUID.fromString(parts[parts.length - 2]);
    }

    @Test void storesMetadataAndBytesWithoutTrustingNameOrMime() throws Exception {
        beginTx();
        service.save(unit, pdf("../../license.exe"));
        var d = capture();
        assertEquals("VERIFICATION_DOCUMENT", d.getDocumentType());
        assertEquals("license.pdf", d.getFileName());
        assertSame(unit, d.getMedicalUnit()); assertNotNull(d.getUploadedAt());
        Path file = dir.resolve(key(d).toString());
        assertArrayEquals(PDF, Files.readAllBytes(file));
        finishTx(TransactionSynchronization.STATUS_COMMITTED);
        assertTrue(Files.exists(file));
    }
    @Test void multipleDocumentsUseDistinctKeys() {
        beginTx();
        service.save(unit, pdf("a.pdf")); service.save(unit, pdf("b.pdf"));
        var c = ArgumentCaptor.forClass(MedicalVerificationDocument.class);
        verify(repo, times(2)).save(c.capture());
        var docs = c.getAllValues();
        assertNotEquals(docs.get(0).getFileUrl(), docs.get(1).getFileUrl());
        assertSame(unit, docs.get(0).getMedicalUnit()); assertSame(unit, docs.get(1).getMedicalUnit());
        finishTx(TransactionSynchronization.STATUS_COMMITTED);
    }
    @Test void rejectsEmptyFile() {
        assertThrows(ResponseStatusException.class, () -> service.save(unit,
                new MockMultipartFile("document", "x.pdf", "application/pdf", new byte[0])));
        verifyNoInteractions(repo);
    }
    @Test void rejectsOversizeFile() {
        assertThrows(ResponseStatusException.class, () -> service.save(unit,
                new MockMultipartFile("document", "x.pdf", "application/pdf", new byte[5 * 1024 * 1024 + 1])));
        verifyNoInteractions(repo);
    }
    @Test void rejectsFakePdf() {
        assertThrows(ResponseStatusException.class, () -> service.save(unit,
                new MockMultipartFile("document", "x.pdf", "application/pdf", new byte[]{1,2,3})));
        verifyNoInteractions(repo);
    }
    @Test void rejectsSaveWithoutTransaction() {
        assertThrows(IllegalStateException.class, () -> service.save(unit, pdf("a.pdf")));
        verifyNoInteractions(repo);
    }
    @Test void rollbackRemovesFile() {
        beginTx(); service.save(unit, pdf("a.pdf"));
        Path file = dir.resolve(key(capture()).toString()); assertTrue(Files.exists(file));
        finishTx(TransactionSynchronization.STATUS_ROLLED_BACK);
        assertFalse(Files.exists(file));
    }
    @Test void failedDatabaseSaveCanBeCleanedOnRollback() throws Exception {
        beginTx();
        when(repo.save(any(MedicalVerificationDocument.class))).thenThrow(new IllegalStateException("DB error"));
        assertThrows(IllegalStateException.class, () -> service.save(unit, pdf("a.pdf")));
        finishTx(TransactionSynchronization.STATUS_ROLLED_BACK);
        try (var files = Files.list(dir)) { assertEquals(0L, files.count()); }
    }
    @Test void downloadsStoredFile() {
        beginTx(); service.save(unit, pdf("a.pdf"));
        var d = capture(); UUID key = key(d);
        finishTx(TransactionSynchronization.STATUS_COMMITTED);
        when(repo.findByFileUrl(d.getFileUrl())).thenReturn(Optional.of(d));
        var result = service.download(key);
        assertEquals("a.pdf", result.fileName()); assertArrayEquals(PDF, result.bytes());
    }
    @Test void rejectsUnknownFileKey() {
        UUID key = UUID.randomUUID();
        when(repo.findByFileUrl("/api/medical-units/documents/" + key + "/file")).thenReturn(Optional.empty());
        var error = assertThrows(ResponseStatusException.class, () -> service.download(key));
        assertEquals(404, error.getStatusCode().value());
    }
    @Test void listsMultipleDocuments() {
        var a = new MedicalVerificationDocument(); a.setMedicalUnit(unit); a.setDocumentId(1);
        a.setUploadedAt(LocalDateTime.now()); a.setFileName("a.pdf");
        var b = new MedicalVerificationDocument(); b.setMedicalUnit(unit); b.setDocumentId(2);
        b.setUploadedAt(LocalDateTime.now()); b.setFileName("b.pdf");
        when(units.existsById(21)).thenReturn(true);
        when(repo.findAllByMedicalUnit_MedicalUnitIdOrderByUploadedAtDescDocumentIdDesc(21)).thenReturn(List.of(b,a));
        var list = service.getByMedicalUnit(21);
        assertEquals(2, list.size()); assertEquals(2, list.get(0).documentId());
    }
}