package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalWorkflowDtos.ScreeningRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.BloodTestRequest;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.MedicalWorkflowServiceImpl;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MedicalWorkflowServiceTest {
    @Mock UserRepository userRepo;
    @Mock PermissionService permissionService;
    @Mock DonationEventRepository eventRepo;
    @Mock EventRegistrationRepository registrationRepo;
    @Mock HealthScreeningRepository screeningRepo;
    @Mock DonationRecordRepository donationRepo;
    @Mock BloodTestRepository testRepo;
    @Mock DonationCooldownService cooldownService;
    @Mock EntityManager em;
    @Mock NotificationWriter notifications;
    @InjectMocks MedicalWorkflowServiceImpl service;
    private User actor(RoleName name) {
        User u=new User(); u.setUserId(57); u.setUserStatus(UserStatus.ACTIVE); u.setEmailVerified(true);
        Role r=new Role(); r.setRoleName(name); u.setRole(r); return u;
    }
    private MedicalUnit unit(int id) {
        MedicalUnit m=new MedicalUnit(); m.setMedicalUnitId(id); m.setApprovalStatus(ApprovalStatus.APPROVED);
        m.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE); return m;
    }
    private User staff() {
        User u=actor(RoleName.STAFF); Employee e=new Employee(); e.setEmployeeId(2); e.setEmploymentStatus(EmploymentStatus.ACTIVE);
        e.setMedicalUnit(unit(4)); e.setUser(u); u.setEmployee(e); return u;
    }
    @Test void medicalCannotPerformScreening() {
        when(userRepo.findByIdWithRole(57)).thenReturn(Optional.of(actor(RoleName.MEDICAL)));
        var ex=assertThrows(ResponseStatusException.class,()->service.screeningQueue(57));
        assertEquals(403,ex.getStatusCode().value()); verifyNoInteractions(permissionService,screeningRepo);
    }
    @Test void activeStaffStillNeedsSpecificPermission() {
        when(userRepo.findByIdWithRole(57)).thenReturn(Optional.of(staff()));
        when(permissionService.hasPermission(57,PermissionCode.STAFF_HEALTH_SCREENING)).thenReturn(false);
        var ex=assertThrows(ResponseStatusException.class,()->service.screeningQueue(57));
        assertEquals(403,ex.getStatusCode().value()); verifyNoInteractions(screeningRepo);
    }
    @Test void staffCannotScreenRegistrationFromAnotherUnit() {
        when(userRepo.findByIdWithRole(57)).thenReturn(Optional.of(staff()));
        when(permissionService.hasPermission(57,PermissionCode.STAFF_HEALTH_SCREENING)).thenReturn(true);
        DonationEvent event=new DonationEvent(); event.setEventId(10); event.setMedicalUnit(unit(5));
        EventRegistration registration=new EventRegistration(); registration.setRegistrationId(1); registration.setEvent(event);
        when(registrationRepo.findById(1)).thenReturn(Optional.of(registration));
        var request=new ScreeningRequest(1,null,null,null,null,ScreeningConclusion.INELIGIBLE,null,null,null);
        var ex=assertThrows(ResponseStatusException.class,()->service.screen(57,request));
        assertEquals(403,ex.getStatusCode().value()); verifyNoInteractions(eventRepo,screeningRepo,cooldownService);
    }
    // Fixture: STAFF đăng nhập employee 2, phiếu hiến do employee 9 lập.
    private DonationRecord completedDonation(PermissionCode permission) {
        User actor=staff();
        when(userRepo.findByIdWithRole(57)).thenReturn(Optional.of(actor));
        when(permissionService.hasPermission(57,permission)).thenReturn(true);
        Employee donationEmployee=new Employee(); donationEmployee.setEmployeeId(9);
        donationEmployee.setMedicalUnit(unit(4));
        User owner=new User(); owner.setUserId(34);
        Citizen citizen=new Citizen(); citizen.setUser(owner);
        DonorProfile donor=new DonorProfile(); donor.setDonorProfileId(1); donor.setCitizen(citizen);
        DonationEvent event=new DonationEvent(); event.setEventId(10); event.setMedicalUnit(unit(4));
        EventRegistration r=new EventRegistration(); r.setRegistrationId(1); r.setEvent(event);
        r.setRegistrationStatus(EventRegistrationStatus.CHECKED_IN);
        r.setCheckedInAt(java.time.LocalDateTime.of(2026,12,9,8,0)); r.setDonorProfile(donor);
        HealthScreening h=new HealthScreening(); h.setScreeningId(11); h.setRegistration(r);
        DonationRecord d=new DonationRecord(); d.setDonationId(12); d.setScreening(h);
        d.setEmployee(donationEmployee); d.setDonationStatus(DonationStatus.COMPLETED);
        when(donationRepo.findById(12)).thenReturn(Optional.of(d));
        when(screeningRepo.findById(11)).thenReturn(Optional.of(h));
        when(registrationRepo.findById(1)).thenReturn(Optional.of(r));
        when(eventRepo.findByIdForUpdate(10)).thenReturn(Optional.of(event));
        when(userRepo.findByIdForUpdate(34)).thenReturn(Optional.of(owner));
        when(testRepo.saveAndFlush(any(BloodTest.class))).thenAnswer(inv -> {
            BloodTest t=inv.getArgument(0); t.setTestId(13); return t;
        });
        return d;
    }
    private BloodTestRequest negativeTest() {
        return new BloodTestRequest(null,null,BloodTestResult.NEGATIVE,BloodTestResult.NEGATIVE,
                BloodTestResult.NEGATIVE,BloodTestResult.NEGATIVE,BloodTestConclusion.QUALIFIED,"Synthetic IT");
    }
    private BloodTest existingDraft(DonationRecord d) {
        Employee originalRecorder=new Employee(); originalRecorder.setEmployeeId(8);
        originalRecorder.setMedicalUnit(unit(4));
        BloodTest t=new BloodTest(); t.setTestId(13); t.setDonation(d); t.setEmployee(originalRecorder);
        t.setTestDate(java.time.LocalDateTime.now().minusMinutes(1));
        t.setHiv(BloodTestResult.NEGATIVE); t.setHepatitisB(BloodTestResult.NEGATIVE);
        t.setHepatitisC(BloodTestResult.NEGATIVE); t.setSyphilis(BloodTestResult.NEGATIVE);
        t.setConclusion(BloodTestConclusion.QUALIFIED);
        when(testRepo.findById(13)).thenReturn(Optional.of(t));
        return t;
    }
    @Test void testRecorderIsAuthenticatedStaffNotDonationEmployee() {
        DonationRecord d=completedDonation(PermissionCode.STAFF_RECORD_BLOOD_TESTS);
        var response=service.recordTest(57,12,negativeTest());
        assertEquals(2,response.employeeId());
        assertEquals(9,d.getEmployee().getEmployeeId());
        verify(testRepo).saveAndFlush(argThat(t -> t.getEmployee().getEmployeeId().equals(2)
                && t.getDonation().getDonationId().equals(12)));
    }
    @Test void anotherAuthorizedStaffMayEditDraftWithoutReplacingRecorder() {
        BloodTest t=existingDraft(completedDonation(PermissionCode.STAFF_RECORD_BLOOD_TESTS));
        var response=service.updateTest(57,13,negativeTest());
        assertEquals(8,response.employeeId());
        assertEquals(8,t.getEmployee().getEmployeeId());
        verify(testRepo).saveAndFlush(t);
    }
    @Test void anotherAuthorizedStaffMayPublishWithoutReplacingRecorder() {
        BloodTest t=existingDraft(completedDonation(PermissionCode.STAFF_PUBLISH_BLOOD_TESTS));
        var response=service.publishTest(57,13);
        assertEquals(8,response.employeeId());
        assertEquals(8,t.getEmployee().getEmployeeId());
        assertNotNull(response.publishedAt());
        verify(testRepo).saveAndFlush(t);
    }

}