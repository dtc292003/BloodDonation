package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.Citizen;
import com.example.blooddonation.entity.DonorProfile;
import com.example.blooddonation.entity.Role;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.CitizenRepository;
import com.example.blooddonation.repository.DonorProfileRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.service.impl.DonorProfileServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.BeforeEach;
import com.example.blooddonation.repository.DonationRecordRepository;
import com.example.blooddonation.repository.HealthScreeningRepository;
import com.example.blooddonation.service.impl.DonationCooldownServiceImpl;
import com.example.blooddonation.entity.DonationRecord;
import java.util.List;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DonorProfileServiceTest {
    private static final int UID = 10;
    private static final int CID = 4;
    private static final BigDecimal HEIGHT = new BigDecimal("165.00");
    private static final BigDecimal WEIGHT = new BigDecimal("55.00");
    @Mock DonorProfileRepository donorProfileRepo;
    @Mock UserRepository userRepo;
    @Mock CitizenRepository citizenRepo;
    @Mock DonationRecordRepository donationRecordRepo;
    @Mock HealthScreeningRepository healthScreeningRepo;
    DonorProfileServiceImpl service;

    @BeforeEach void setup() {
        var cooldown = new DonationCooldownServiceImpl(donationRecordRepo, donorProfileRepo, healthScreeningRepo);
        service = new DonorProfileServiceImpl(donorProfileRepo, userRepo, citizenRepo, cooldown);
    }

    private User account(RoleName roleName) {
        User u = new User();
        u.setUserId(UID);
        Role role = new Role();
        role.setRoleName(roleName);
        u.setRole(role);
        u.setEmailVerified(true);
        u.setUserStatus(UserStatus.ACTIVE);
        return u;
    }

    private User writer() {
        User u = account(RoleName.USER);
        when(userRepo.findByIdForUpdate(UID)).thenReturn(Optional.of(u));
        return u;
    }

    private Citizen mockCitizen(User u) {
        Citizen citizen = new Citizen();
        citizen.setCitizenId(CID);
        citizen.setUser(u);
        when(citizenRepo.findByUser_UserId(u.getUserId())).thenReturn(Optional.of(citizen));
        return citizen;
    }

    private void writerWithCitizen() {
        mockCitizen(writer());
    }

    private DonorProfile existing(User u) {
        DonorProfile d = new DonorProfile();
        d.setDonorProfileId(7);
        d.setCitizen(mockCitizen(u));
        d.setHeight(HEIGHT);
        d.setWeight(WEIGHT);
        d.setDonorStatus(DonorStatus.AVAILABLE);
        d.setAvailableForMatching(false);
        d.setBloodTypeName("O+");
        d.setBloodTypeSource(BloodTypeSource.SELF_REPORTED);
        d.setBloodTypeUpdatedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
        when(donorProfileRepo.findByCitizen_CitizenId(CID)).thenReturn(Optional.of(d));
        return d;
    }

    private void save() {
        when(donorProfileRepo.saveAndFlush(any(DonorProfile.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private CreateDonorProfileRequest create(String blood, BigDecimal height,
                                             LocalDate date, DonationType type) {
        return new CreateDonorProfileRequest(blood, height, WEIGHT, false, date, type);
    }

    private UpdateDonorProfileRequest blood(String value, boolean clear) {
        return new UpdateDonorProfileRequest(value, null, null, null, null, null, clear, false);
    }

    @Test void createsProfileWithUnknownBloodType() {
        writerWithCitizen(); save();
        var r = service.createDonorProfile(UID, create(null, HEIGHT, null, null));
        assertEquals(UID, r.userId());
        verify(citizenRepo).findByUser_UserId(UID);
        verify(donorProfileRepo).existsByCitizen_CitizenId(CID);
        verify(donorProfileRepo).saveAndFlush(argThat(d ->
                d.getCitizen() != null && Integer.valueOf(CID).equals(d.getCitizen().getCitizenId())
                        && Integer.valueOf(UID).equals(d.getCitizen().getUser().getUserId())));
        assertNull(r.bloodTypeName());
        assertEquals(BloodTypeSource.UNKNOWN, r.bloodTypeSource());
        assertNull(r.bloodTypeUpdatedAt());
        assertEquals(DonorStatus.AVAILABLE, r.donorStatus());
        assertFalse(r.isAvailableForMatching());
        assertNull(r.lastDonationDate());
        assertNull(r.nextEligibleDate());
    }

    @Test void normalizesBloodTypeAndKeepsSelfReportedHistorySeparate() {
        writerWithCitizen(); save();
        var date = LocalDate.of(2025, 1, 1);
        var r = service.createDonorProfile(UID, create(" ab+ ", HEIGHT, date, DonationType.WHOLE_BLOOD));
        assertEquals("AB+", r.bloodTypeName());
        assertEquals(BloodTypeSource.SELF_REPORTED, r.bloodTypeSource());
        assertNotNull(r.bloodTypeUpdatedAt());
        assertEquals(date, r.selfReportedLastDonationDate());
        assertNull(r.lastDonationDate());
        assertNull(r.nextEligibleDate());
    }

    @Test void duplicateProfileDenied() {
        writerWithCitizen();
        when(donorProfileRepo.existsByCitizen_CitizenId(CID)).thenReturn(true);
        assertThrows(DuplicateResourceException.class,
                () -> service.createDonorProfile(UID, create(null, HEIGHT, null, null)));
        verify(donorProfileRepo, never()).saveAndFlush(any(DonorProfile.class));
    }

    @Test void missingCitizenPreventsProfileCreation() {
        writer();
        when(citizenRepo.findByUser_UserId(UID)).thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class,
                () -> service.createDonorProfile(UID, create(null, HEIGHT, null, null)));
        verifyNoInteractions(donorProfileRepo);
    }

    @Test void nonUserDenied() {
        when(userRepo.findByIdForUpdate(UID)).thenReturn(Optional.of(account(RoleName.STAFF)));
        assertThrows(AccessDeniedException.class,
                () -> service.createDonorProfile(UID, create(null, HEIGHT, null, null)));
        verifyNoInteractions(citizenRepo, donorProfileRepo);
    }

    @Test void lockedUserDenied() {
        writer().setUserStatus(UserStatus.LOCKED);
        assertThrows(AccessDeniedException.class,
                () -> service.createDonorProfile(UID, create(null, HEIGHT, null, null)));
        verifyNoInteractions(citizenRepo, donorProfileRepo);
    }

    @Test void unverifiedUserDenied() {
        writer().setEmailVerified(false);
        assertThrows(AccessDeniedException.class,
                () -> service.createDonorProfile(UID, create(null, HEIGHT, null, null)));
        verifyNoInteractions(citizenRepo, donorProfileRepo);
    }

    @Test void rejectsInvalidMeasure() {
        writerWithCitizen();
        for (BigDecimal height : new BigDecimal[]{null, BigDecimal.ZERO,
                new BigDecimal("1000"), new BigDecimal("165.123")}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.createDonorProfile(UID, create(null, height, null, null)));
        }
        verify(donorProfileRepo, never()).saveAndFlush(any(DonorProfile.class));
    }

    @Test void rejectsInvalidBloodType() {
        writerWithCitizen();
        assertThrows(IllegalArgumentException.class,
                () -> service.createDonorProfile(UID, create("AB", HEIGHT, null, null)));
        verify(donorProfileRepo, never()).saveAndFlush(any(DonorProfile.class));
    }

    @Test void rejectsIncompleteOrFutureHistory() {
        writerWithCitizen();
        assertThrows(IllegalArgumentException.class,
                () -> service.createDonorProfile(UID, create(null, HEIGHT, LocalDate.of(2025, 1, 1), null)));
        assertThrows(IllegalArgumentException.class,
                () -> service.createDonorProfile(UID, create(null, HEIGHT,
                        LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1), DonationType.WHOLE_BLOOD)));
        verify(donorProfileRepo, never()).saveAndFlush(any(DonorProfile.class));
    }

    @Test void readsOnlyActorProfile() {
        User u = account(RoleName.USER);
        when(userRepo.findByIdWithRole(UID)).thenReturn(Optional.of(u));
        existing(u);
        var r = service.getMyDonorProfile(UID);
        assertEquals(7, r.donorId());
        assertEquals(UID, r.userId());
        verify(citizenRepo).findByUser_UserId(UID);
        verify(donorProfileRepo).findByCitizen_CitizenId(CID);
    }

    @Test void missingProfileIsNotFound() {
        User u = account(RoleName.USER);
        when(userRepo.findByIdWithRole(UID)).thenReturn(Optional.of(u));
        mockCitizen(u);
        when(donorProfileRepo.findByCitizen_CitizenId(CID)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.getMyDonorProfile(UID));
    }

    @Test void refusesOverwriteOrClearVerifiedBloodType() {
        DonorProfile d = existing(writer());
        d.setBloodTypeSource(BloodTypeSource.MEDICAL_VERIFIED);
        assertThrows(IllegalArgumentException.class, () -> service.updateDonorProfile(UID, blood("A+", false)));
        assertThrows(IllegalArgumentException.class, () -> service.updateDonorProfile(UID, blood(null, true)));
        assertEquals("O+", d.getBloodTypeName());
        assertEquals(BloodTypeSource.MEDICAL_VERIFIED, d.getBloodTypeSource());
        verify(donorProfileRepo, never()).saveAndFlush(any(DonorProfile.class));
    }

    @Test void sameVerifiedBloodTypeKeepsSourceAndTimestamp() {
        DonorProfile d = existing(writer()); save();
        d.setBloodTypeSource(BloodTypeSource.MEDICAL_VERIFIED);
        var old = d.getBloodTypeUpdatedAt();
        var r = service.updateDonorProfile(UID, blood("o+", false));
        assertEquals(BloodTypeSource.MEDICAL_VERIFIED, r.bloodTypeSource());
        assertEquals(old, r.bloodTypeUpdatedAt());
    }

    @Test void clearsSelfReportedBloodType() {
        existing(writer()); save();
        var r = service.updateDonorProfile(UID, blood(null, true));
        assertNull(r.bloodTypeName());
        assertNull(r.bloodTypeUpdatedAt());
        assertEquals(BloodTypeSource.UNKNOWN, r.bloodTypeSource());
    }

    @Test void consentIndependentOfCooldownAndVerifiedDates() {
        DonorProfile d = existing(writer()); save();
        var record = new DonationRecord();
        record.setDonationDate(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(3));
        record.setDonationType(DonationType.WHOLE_BLOOD);
        when(donationRecordRepo.findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(
                7, DonationStatus.COMPLETED)).thenReturn(List.of(record));
        var r = service.updateDonorProfile(UID, new UpdateDonorProfileRequest(
                null, null, null, true, null, null, false, false));
        assertTrue(r.isAvailableForMatching());
        assertEquals(DonorStatus.COOLDOWN, r.donorStatus());
        assertEquals(record.getDonationDate().toLocalDate(), r.lastDonationDate());
        assertEquals(record.getDonationDate().plusDays(84).toLocalDate(), r.nextEligibleDate());
    }

    @Test void oldUnclassifiedProfileCannotOptInYet() {
        existing(writer()).setDonorStatus(null);
        assertThrows(IllegalArgumentException.class, () -> service.updateDonorProfile(UID,
                new UpdateDonorProfileRequest(null, null, null, true, null, null, false, false)));
        verify(donorProfileRepo, never()).saveAndFlush(any(DonorProfile.class));
    }

    @Test void recentSelfReportKeepsOfficialDatesEmpty() {
        writerWithCitizen(); save();
        var r = service.createDonorProfile(UID, create("O+", HEIGHT,
                LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")), DonationType.WHOLE_BLOOD));
        assertEquals(DonorStatus.AVAILABLE, r.donorStatus());
        assertNull(r.lastDonationDate());
        assertNull(r.nextEligibleDate());
    }

    @Test void readComputesExpiredCooldownWithoutDatabaseWrite() {
        User u = account(RoleName.USER);
        when(userRepo.findByIdWithRole(UID)).thenReturn(Optional.of(u));
        var d = existing(u);
        d.setDonorStatus(DonorStatus.COOLDOWN);
        var record = new DonationRecord();
        record.setDonationDate(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(90));
        record.setDonationType(DonationType.WHOLE_BLOOD);
        when(donationRecordRepo.findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(
                7, DonationStatus.COMPLETED)).thenReturn(List.of(record));
        var r = service.getMyDonorProfile(UID);
        assertEquals(DonorStatus.AVAILABLE, r.donorStatus());
        assertEquals(DonorStatus.COOLDOWN, d.getDonorStatus());
        verify(donorProfileRepo, never()).saveAndFlush(any(DonorProfile.class));
    }
}