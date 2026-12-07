package com.example.blooddonation.service;

import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.service.impl.DonationCooldownServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DonationCooldownServiceTest {
    @Mock DonationRecordRepository donationRecordRepo;
    @Mock DonorProfileRepository donorProfileRepo;
    @Mock HealthScreeningRepository healthScreeningRepo;
    @InjectMocks DonationCooldownServiceImpl service;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private DonorProfile donor(Integer id) {
        User u = new User(); u.setUserId(34);
        Citizen citizen = new Citizen();
        citizen.setCitizenId(4);
        citizen.setUser(u);
        DonorProfile d = new DonorProfile();
        d.setDonorProfileId(id);
        d.setCitizen(citizen);
        d.setDonorStatus(DonorStatus.AVAILABLE); d.setAvailableForMatching(true);
        return d;
    }
    @Test void invalidId() {
        assertThrows(IllegalArgumentException.class, () -> service.checkCooldown(null));
        assertThrows(IllegalArgumentException.class, () -> service.checkCooldown(0));
        verifyNoInteractions(donationRecordRepo, donorProfileRepo, healthScreeningRepo);
    }
    @Test void missingCitizenIsRejectedBeforeHistoryQueries() {
        DonorProfile d = donor(1);
        d.setCitizen(null);
        assertThrows(IllegalArgumentException.class, () -> service.assess(d));
        verifyNoInteractions(donationRecordRepo, donorProfileRepo, healthScreeningRepo);
    }
    @Test void missingProfile() {
        when(donorProfileRepo.findById(1)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.checkCooldown(1));
    }
    @Test void legacyCheckReadsCompletedHistoryAndBothScreeningSources() {
        var d = donor(1);
        when(donorProfileRepo.findById(1)).thenReturn(Optional.of(d));
        DonationRecord record = new DonationRecord();
        record.setDonationDate(LocalDateTime.now(VN).minusDays(5));
        record.setDonationType(DonationType.WHOLE_BLOOD);
        when(donationRecordRepo.findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(1, DonationStatus.COMPLETED))
                .thenReturn(List.of(record));
        when(healthScreeningRepo.findAllForDonor(34, 1)).thenReturn(List.of());
        var a = service.checkCooldown(1);
        assertFalse(a.meetsMinimumInterval());
        assertFalse(a.requiresMedicalReview());
        assertEquals(record.getDonationDate().plusDays(84), a.nextAllowedAt());
        assertEquals(DonorStatus.AVAILABLE, d.getDonorStatus()); // read-only
        verify(healthScreeningRepo).findAllForDonor(34, 1);
    }
    @Test void newDonorUsesNoHistoryQueries() {
        var d = donor(null);
        d.setSelfReportedLastDonationDate(LocalDateTime.now(VN).toLocalDate());
        d.setSelfReportedDonationType(DonationType.WHOLE_BLOOD);
        service.refreshOfficialStatus(d);
        assertEquals(DonorStatus.AVAILABLE, d.getDonorStatus());
        assertNull(d.getLastDonationDate());
        assertNull(d.getNextEligibleDate());
        assertFalse(service.assess(d).meetsMinimumInterval());
        verifyNoInteractions(donationRecordRepo, donorProfileRepo, healthScreeningRepo);
    }
    @Test void refreshUsesConfirmedHistoryButDoesNotChangeOptIn() {
        var d = donor(1);
        DonationRecord record = new DonationRecord();
        record.setDonationDate(LocalDateTime.now(VN).minusDays(3));
        record.setDonationType(DonationType.PLATELETS);
        when(donationRecordRepo.findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(1, DonationStatus.COMPLETED))
                .thenReturn(List.of(record));
        service.refreshOfficialStatus(d);
        assertEquals(DonorStatus.COOLDOWN, d.getDonorStatus());
        assertEquals(record.getDonationDate().toLocalDate(), d.getLastDonationDate());
        assertEquals(record.getDonationDate().plusDays(21).toLocalDate(), d.getNextEligibleDate());
        assertTrue(d.getAvailableForMatching());
        verifyNoInteractions(donorProfileRepo); // caller saves/flushes.
    }
    @Test void refreshUsesScreeningDeferral() {
        var d = donor(1);
        var s = new HealthScreening();
        s.setScreeningDate(LocalDateTime.now(VN).minusDays(1));
        s.setScreeningConclusion(ScreeningConclusion.DEFERRED);
        s.setDeferralUntil(LocalDateTime.now(VN).toLocalDate().plusDays(3));
        when(healthScreeningRepo.findAllForDonor(34, 1)).thenReturn(List.of(s));
        service.refreshOfficialStatus(d);
        assertEquals(DonorStatus.COOLDOWN, d.getDonorStatus());
        assertEquals(s.getDeferralUntil().plusDays(1), d.getNextEligibleDate());
        assertNull(d.getLastDonationDate());
    }
}