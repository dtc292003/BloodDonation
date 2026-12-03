package com.example.blooddonation.service;

import com.example.blooddonation.dto.ResendOtpRequest;
import com.example.blooddonation.dto.VerifyEmailRequest;
import com.example.blooddonation.entity.EmailOTP;
import com.example.blooddonation.entity.Role;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.OtpPurpose;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.exception.InvalidOtpException;
import com.example.blooddonation.repository.EmailOTPRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.service.impl.EmailOtpServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailOtpServiceTest {

    private static final String EMAIL = "test@example.com";
    private static final String OTP = "012345";
    private static final OtpPurpose PURPOSE = OtpPurpose.EMAIL_VERIFICATION;
    // Base64 hợp lệ dùng cho mock hash, không phải OTP thật.
    private static final String HASH = "AQIDBA==";

    @Mock private EmailOTPRepository emailOtpRepo;
    @Mock private UserRepository userRepo;
    @Mock private OtpGenerator otpGenerator;
    @Mock private OtpHashService otpHashService;
    @Mock private ApplicationEventPublisher eventPublisher;
    @InjectMocks private EmailOtpServiceImpl service;

    private User pendingUser(RoleName roleName) {
        Role role = new Role();
        role.setRoleName(roleName);
        User user = new User();
        user.setUserId(1);
        user.setEmail(EMAIL);
        user.setRole(role);
        user.setEmailVerified(false);
        user.setUserStatus(UserStatus.PENDING_EMAIL);
        return user;
    }

    private EmailOTP mockVerification(User user) {
        EmailOTP otp = new EmailOTP();
        otp.setUser(user);
        otp.setPurpose(PURPOSE);
        otp.setOtpHash(HASH);
        otp.setAttemptCount(0);
        otp.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        otp.setExpiresAt(LocalDateTime.now().plusMinutes(4));
        when(userRepo.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(user));
        when(emailOtpRepo.findFirstByUser_UserIdAndPurposeOrderByCreatedAtDescOtpIdDesc(
                1, PURPOSE)).thenReturn(Optional.of(otp));
        return otp;
    }

    @Test
    void shouldCreateOtpAndPublishMailEvent() {
        User user = pendingUser(RoleName.USER);
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(user));
        when(emailOtpRepo.findFirstByUser_UserIdAndPurposeOrderByCreatedAtDescOtpIdDesc(
                1, PURPOSE)).thenReturn(Optional.empty());
        when(otpGenerator.generateOtp()).thenReturn(OTP);
        when(otpHashService.hash(1, PURPOSE, OTP)).thenReturn(HASH);

        service.createAndSendOtp(1);

        ArgumentCaptor<EmailOTP> captor = ArgumentCaptor.forClass(EmailOTP.class);
        verify(emailOtpRepo).save(captor.capture());
        EmailOTP stored = captor.getValue();
        assertEquals(user, stored.getUser());
        assertEquals(PURPOSE, stored.getPurpose());
        assertEquals(HASH, stored.getOtpHash());
        assertEquals(stored.getCreatedAt().plusMinutes(5), stored.getExpiresAt());
        assertEquals(0, stored.getAttemptCount());
        assertNull(stored.getUsedAt());
        verify(eventPublisher).publishEvent(new OtpMailEvent(EMAIL, OTP));
    }

    @Test
    void shouldActivateUserAfterVerification() {
        User user = pendingUser(RoleName.USER);
        EmailOTP otp = mockVerification(user);
        when(otpHashService.hash(1, PURPOSE, OTP)).thenReturn(HASH);
        service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP));
        assertTrue(user.getEmailVerified());
        assertEquals(UserStatus.ACTIVE, user.getUserStatus());
        assertNotNull(otp.getUsedAt());
        verify(userRepo).save(user);
        verify(emailOtpRepo).save(otp);
    }

    @Test
    void shouldMoveMedicalToPendingApproval() {
        User user = pendingUser(RoleName.MEDICAL);
        EmailOTP otp = mockVerification(user);
        when(otpHashService.hash(1, PURPOSE, OTP)).thenReturn(HASH);
        service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP));
        assertTrue(user.getEmailVerified());
        assertEquals(UserStatus.PENDING_APPROVAL, user.getUserStatus());
        assertNotNull(otp.getUsedAt());
        verify(userRepo).save(user);
    }

    @Test
    void wrongOtpShouldIncreaseAttemptCount() {
        User user = pendingUser(RoleName.USER);
        EmailOTP otp = mockVerification(user);
        when(otpHashService.hash(1, PURPOSE, "999999")).thenReturn("BQYHCA==");
        assertThrows(InvalidOtpException.class,
                () -> service.verifyEmail(new VerifyEmailRequest(EMAIL, "999999")));
        assertEquals(1, otp.getAttemptCount());
        assertNull(otp.getUsedAt());
        verify(emailOtpRepo).save(otp);
        verify(userRepo, never()).save(any(User.class));
    }

    @Test
    void shouldRejectExpiredOtp() {
        User user = pendingUser(RoleName.USER);
        EmailOTP otp = mockVerification(user);
        otp.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        assertThrows(InvalidOtpException.class,
                () -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
        verifyNoInteractions(otpHashService);
        verify(userRepo, never()).save(any(User.class));
    }

    @Test
    void shouldRejectOtpAfterFiveFailedAttempts() {
        User user = pendingUser(RoleName.USER);
        EmailOTP otp = mockVerification(user);
        otp.setAttemptCount(5);
        assertThrows(InvalidOtpException.class,
                () -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
        verifyNoInteractions(otpHashService);
        verify(userRepo, never()).save(any(User.class));
    }

    @Test
    void shouldRejectAlreadyUsedOtp() {
        User user = pendingUser(RoleName.USER);
        EmailOTP otp = mockVerification(user);
        otp.setUsedAt(LocalDateTime.now());
        assertThrows(InvalidOtpException.class,
                () -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
        verifyNoInteractions(otpHashService);
        verify(userRepo, never()).save(any(User.class));
    }

    @Test
    void staffCannotRequestRegistrationOtp() {
        User user = pendingUser(RoleName.STAFF);
        user.setMustChangePassword(true);
        when(userRepo.findByIdForUpdate(1)).thenReturn(Optional.of(user));
        assertThrows(IllegalArgumentException.class, () -> service.createAndSendOtp(1));
        verifyNoInteractions(emailOtpRepo, otpGenerator, eventPublisher);
    }

    @Test
    void staffCannotVerifyOrResendRegistrationOtp() {
        User user = pendingUser(RoleName.STAFF);
        user.setMustChangePassword(true);
        when(userRepo.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(user));
        assertThrows(InvalidOtpException.class,
                () -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
        service.resendOtp(new ResendOtpRequest(EMAIL));
        verifyNoInteractions(emailOtpRepo, otpGenerator, eventPublisher);
        assertFalse(user.getEmailVerified());
        assertEquals(UserStatus.PENDING_EMAIL, user.getUserStatus());
    }

    @Test
    void resendUnknownEmailDoesNotSendOtp() {
        when(userRepo.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());
        service.resendOtp(new ResendOtpRequest(EMAIL));
        verifyNoInteractions(emailOtpRepo, otpGenerator, otpHashService, eventPublisher);
    }

    @Test
    void resendWithinSixtySecondsDoesNotSendOtp() {
        User user = pendingUser(RoleName.USER);
        EmailOTP otp = mockVerification(user);
        otp.setCreatedAt(LocalDateTime.now().minusSeconds(10));
        service.resendOtp(new ResendOtpRequest(EMAIL));
        verify(emailOtpRepo, never()).save(any(EmailOTP.class));
        verifyNoInteractions(otpGenerator, otpHashService, eventPublisher);
    }

    @Test
    void resendAfterSixtySecondsCreatesNewOtp() {
        User user = pendingUser(RoleName.USER);
        EmailOTP previous = mockVerification(user);
        previous.setCreatedAt(LocalDateTime.now().minusMinutes(2));
        when(otpGenerator.generateOtp()).thenReturn(OTP);
        when(otpHashService.hash(1, PURPOSE, OTP)).thenReturn(HASH);
        service.resendOtp(new ResendOtpRequest(EMAIL));
        ArgumentCaptor<EmailOTP> captor = ArgumentCaptor.forClass(EmailOTP.class);
        verify(emailOtpRepo).save(captor.capture());
        assertNotSame(previous, captor.getValue());
        assertEquals(0, captor.getValue().getAttemptCount());
        verify(emailOtpRepo, times(1))
                .findFirstByUser_UserIdAndPurposeOrderByCreatedAtDescOtpIdDesc(1, PURPOSE);
        verify(eventPublisher).publishEvent(new OtpMailEvent(EMAIL, OTP));
    }

    @Test
    void adminCannotUseRegistrationOtp() {
        User user = pendingUser(RoleName.ADMIN);
        when(userRepo.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(user));
        assertThrows(InvalidOtpException.class,
                () -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
        service.resendOtp(new ResendOtpRequest(EMAIL));
        verifyNoInteractions(emailOtpRepo, otpGenerator, otpHashService, eventPublisher);
    }

    @Test
    void alreadyVerifiedUserCannotResendOtp() {
        User user = pendingUser(RoleName.USER);
        user.setEmailVerified(true);
        user.setUserStatus(UserStatus.ACTIVE);
        when(userRepo.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(user));
        service.resendOtp(new ResendOtpRequest(EMAIL));
        verifyNoInteractions(emailOtpRepo, otpGenerator, otpHashService, eventPublisher);
    }
}