package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.MedicalRegistrationServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MedicalRegistrationServiceTest {
    @Mock UserRepository userRepo;
    @Mock RoleRepository roleRepo;
    @Mock MedicalUnitRepository medicalUnitRepo;
    @Mock PasswordEncoder passwordEncoder;
    @Mock EmailOtpService emailOtpService;
    @Mock MedicalVerificationDocumentService documentService;
    @InjectMocks MedicalRegistrationServiceImpl service;

    private MedicalRegisterRequest request() {
        return new MedicalRegisterRequest("  MEDICAL@example.com  ", "Test@123456",
                new NewMedicalUnitRequest("Đơn vị thử nghiệm", "Bệnh viện", "TEST-LICENSE-01",
                        "Người đại diện thử nghiệm", null, "0900000000", "Địa chỉ thử nghiệm", null));
    }

    private MockMultipartFile document() {
        return new MockMultipartFile("document", "test.pdf", "application/pdf", new byte[]{37,80,68,70,45});
    }

    private void stubRegistration() {
        Role role = new Role(); role.setRoleName(RoleName.MEDICAL);
        when(roleRepo.findByRoleName(RoleName.MEDICAL)).thenReturn(Optional.of(role));
        when(passwordEncoder.encode("Test@123456")).thenReturn("hash");
        when(userRepo.saveAndFlush(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0); u.setUserId(11); return u;
        });
        when(medicalUnitRepo.saveAndFlush(any(MedicalUnit.class))).thenAnswer(i -> {
            MedicalUnit m = i.getArgument(0); m.setMedicalUnitId(21); return m;
        });
    }

    @Test
    void registersOwnerBeforeUnitAndSendsOtpAfterDocument() {
        stubRegistration();
        var file = document();
        var result = service.registerWithDocument(request(), file);
        ArgumentCaptor<User> uc = ArgumentCaptor.forClass(User.class);
        ArgumentCaptor<MedicalUnit> mc = ArgumentCaptor.forClass(MedicalUnit.class);
        InOrder order = inOrder(userRepo, medicalUnitRepo, documentService, emailOtpService);
        order.verify(userRepo).saveAndFlush(uc.capture());
        order.verify(medicalUnitRepo).saveAndFlush(mc.capture());
        order.verify(documentService).save(mc.getValue(), file);
        order.verify(emailOtpService).createAndSendOtp(11);
        User u = uc.getValue(); MedicalUnit m = mc.getValue();
        assertSame(u, m.getUser()); assertSame(m, u.getMedicalUnit());
        assertEquals("medical@example.com", u.getEmail());
        assertEquals("hash", u.getPasswordHash());
        assertEquals(UserStatus.PENDING_EMAIL, u.getUserStatus());
        assertFalse(u.getEmailVerified());
        assertEquals(ApprovalStatus.PENDING, m.getApprovalStatus());
        assertEquals(MedicalUnitStatus.INACTIVE, m.getMedicalUnitStatus());
        assertEquals("TEST-LICENSE-01", m.getLicenseNumber());
        assertNull(m.getReviewer()); assertFalse(m.isOperational());
        assertEquals(11, result.userId()); assertEquals(21, result.medicalUnitId());
    }

    @Test
    void rejectsDuplicateEmailBeforeSaving() {
        when(userRepo.existsByEmail("medical@example.com")).thenReturn(true);
        assertThrows(DuplicateResourceException.class, () -> service.registerWithDocument(request(), document()));
        verify(userRepo, never()).saveAndFlush(any(User.class));
        verifyNoInteractions(documentService, emailOtpService, medicalUnitRepo);
    }

    @Test
    void rejectsDuplicateLicenseBeforeSaving() {
        when(medicalUnitRepo.existsByLicenseNumber("TEST-LICENSE-01")).thenReturn(true);
        assertThrows(DuplicateResourceException.class, () -> service.registerWithDocument(request(), document()));
        verify(userRepo, never()).saveAndFlush(any(User.class));
        verifyNoInteractions(documentService, emailOtpService, roleRepo);
    }

    @Test
    void rejectsMissingDocument() {
        assertThrows(IllegalArgumentException.class, () -> service.registerWithDocument(request(), null));
        verifyNoInteractions(userRepo, medicalUnitRepo, emailOtpService);
    }

    @Test
    void documentFailureDoesNotPublishOtp() {
        stubRegistration();
        doThrow(new IllegalArgumentException("Tài liệu không hợp lệ"))
                .when(documentService).save(any(MedicalUnit.class), any());
        assertThrows(IllegalArgumentException.class, () -> service.registerWithDocument(request(), document()));
        verifyNoInteractions(emailOtpService);
        // Rollback thật cần integration test với DB; Mockito không chứng minh rollback.
    }
    @Test
    void registersTwoDocumentsBeforeSendingOtp() {
        stubRegistration();
        var first = document();
        var second = document();
        service.registerWithDocuments(request(), List.of(first, second));
        InOrder order = inOrder(documentService, emailOtpService);
        order.verify(documentService).save(any(MedicalUnit.class), same(first));
        order.verify(documentService).save(any(MedicalUnit.class), same(second));
        order.verify(emailOtpService).createAndSendOtp(11);
    }

    @Test
    void rejectsMoreThanFiveDocuments() {
        var file = document();
        assertThrows(IllegalArgumentException.class,
                () -> service.registerWithDocuments(request(), List.of(file,file,file,file,file,file)));
        verifyNoInteractions(userRepo, medicalUnitRepo, documentService, emailOtpService);
    }
}