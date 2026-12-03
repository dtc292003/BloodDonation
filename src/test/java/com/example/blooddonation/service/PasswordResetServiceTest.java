package com.example.blooddonation.service;

import com.example.blooddonation.dto.ForgotPasswordRequest;
import com.example.blooddonation.dto.ResetPasswordRequest;
import com.example.blooddonation.entity.EmailOTP;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.OtpPurpose;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.exception.InvalidOtpException;
import com.example.blooddonation.repository.EmailOTPRepository;
import com.example.blooddonation.repository.RefreshTokenRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.service.impl.PasswordResetServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {
    private static final String EMAIL = "user@example.com";
    private static final String OTP = "012345";
    private static final String HASH = "AQIDBA==";
    private static final String NEW_PASSWORD = "NewPassword@123";
    private static final OtpPurpose PURPOSE = OtpPurpose.PASSWORD_RESET;

    @Mock private UserRepository userRepo;
    @Mock private EmailOTPRepository emailOtpRepo;
    @Mock private RefreshTokenRepository refreshTokenRepo;
    @Mock private OtpGenerator otpGenerator;
    @Mock private OtpHashService otpHashService;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private ApplicationEventPublisher eventPublisher;
    @InjectMocks private PasswordResetServiceImpl service;

    private User user() {
        User user = new User();
        user.setUserId(1);
        user.setEmail(EMAIL);
        user.setEmailVerified(true);
        user.setUserStatus(UserStatus.ACTIVE);
        user.setPasswordHash("old-hash");
        when(userRepo.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(user));
        return user;
    }

    private EmailOTP latest(User user) {
        EmailOTP otp = new EmailOTP();
        otp.setUser(user);
        otp.setPurpose(PURPOSE);
        otp.setOtpHash(HASH);
        otp.setCreatedAt(LocalDateTime.now().minusMinutes(2));
        otp.setExpiresAt(LocalDateTime.now().plusMinutes(3));
        otp.setAttemptCount(0);
        when(emailOtpRepo.findFirstByUser_UserIdAndPurposeOrderByCreatedAtDescOtpIdDesc(1, PURPOSE))
                .thenReturn(Optional.of(otp));
        return otp;
    }

    @Test
    void forgotPasswordStoresHashedOtpAndPublishesEvent() {
        User user = user();
        when(emailOtpRepo.findFirstByUser_UserIdAndPurposeOrderByCreatedAtDescOtpIdDesc(1, PURPOSE))
                .thenReturn(Optional.empty());
        when(otpGenerator.generateOtp()).thenReturn(OTP);
        when(otpHashService.hash(1, PURPOSE, OTP)).thenReturn(HASH);
        service.forgotPassword(new ForgotPasswordRequest(EMAIL));
        ArgumentCaptor<EmailOTP> captor = ArgumentCaptor.forClass(EmailOTP.class);
        verify(emailOtpRepo).save(captor.capture());
        EmailOTP otp = captor.getValue();
        assertEquals(user, otp.getUser());
        assertEquals(PURPOSE, otp.getPurpose());
        assertEquals(HASH, otp.getOtpHash());
        assertEquals(0, otp.getAttemptCount());
        assertEquals(otp.getCreatedAt().plusMinutes(5), otp.getExpiresAt());
        verify(eventPublisher).publishEvent(any(PasswordResetMailEvent.class));
    }

    @Test
    void unknownEmailDoesNotSendOtp() {
        when(userRepo.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());
        service.forgotPassword(new ForgotPasswordRequest(EMAIL));
        verifyNoInteractions(emailOtpRepo, otpGenerator, eventPublisher);
    }

    @Test
    void resendWithinCooldownDoesNotSendOtp() {
        EmailOTP otp = latest(user());
        otp.setCreatedAt(LocalDateTime.now());
        service.forgotPassword(new ForgotPasswordRequest(EMAIL));
        verifyNoInteractions(otpGenerator, eventPublisher);
        verify(emailOtpRepo, never()).save(any());
    }

    @Test
    void temporaryPasswordAccountCannotUsePasswordReset() {
        User user = user();
        user.setMustChangePassword(true);
        service.forgotPassword(new ForgotPasswordRequest(EMAIL));
        assertThrows(InvalidOtpException.class, () -> service.resetPassword(
                new ResetPasswordRequest(EMAIL, OTP, NEW_PASSWORD)));
        verifyNoInteractions(emailOtpRepo, otpGenerator, eventPublisher, passwordEncoder, refreshTokenRepo);
    }

    @Test
    void correctOtpChangesPasswordAndRevokesTokensWithoutUnlockingAccount() {
        User user = user();
        user.setUserStatus(UserStatus.LOCKED);
        EmailOTP otp = latest(user);
        when(otpHashService.hash(1, PURPOSE, OTP)).thenReturn(HASH);
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn("new-hash");
        service.resetPassword(new ResetPasswordRequest(EMAIL, OTP, NEW_PASSWORD));
        assertEquals("new-hash", user.getPasswordHash());
        assertEquals(1, user.getTokenVersion());
        assertEquals(UserStatus.LOCKED, user.getUserStatus());
        assertTrue(user.getEmailVerified());
        assertNotNull(otp.getUsedAt());
        verify(emailOtpRepo).save(otp);
        verify(userRepo).save(user);
        verify(refreshTokenRepo).revokeAllByUserId(eq(1), any(Instant.class));
    }

    @Test
    void incorrectOtpIncrementsAttemptCountOnly() {
        User user = user();
        EmailOTP otp = latest(user);
        when(otpHashService.hash(1, PURPOSE, "999999")).thenReturn("BQYHCA==");
        assertThrows(InvalidOtpException.class, () -> service.resetPassword(
                new ResetPasswordRequest(EMAIL, "999999", NEW_PASSWORD)));
        assertEquals(1, otp.getAttemptCount());
        assertNull(otp.getUsedAt());
        assertEquals("old-hash", user.getPasswordHash());
        verify(emailOtpRepo).save(otp);
        verify(userRepo, never()).save(any());
        verifyNoInteractions(passwordEncoder, refreshTokenRepo);
    }

    @Test
    void expiredOtpCannotResetPassword() {
        EmailOTP otp = latest(user());
        otp.setExpiresAt(LocalDateTime.now().minusSeconds(1));
        assertThrows(InvalidOtpException.class, () -> service.resetPassword(
                new ResetPasswordRequest(EMAIL, OTP, NEW_PASSWORD)));
        verifyNoInteractions(otpHashService, passwordEncoder, refreshTokenRepo);
    }

    @Test
    void usedOtpCannotResetPassword() {
        EmailOTP otp = latest(user());
        otp.setUsedAt(LocalDateTime.now());
        assertThrows(InvalidOtpException.class, () -> service.resetPassword(
                new ResetPasswordRequest(EMAIL, OTP, NEW_PASSWORD)));
        verifyNoInteractions(otpHashService, passwordEncoder, refreshTokenRepo);
    }

    @Test
    void exhaustedOtpCannotResetPassword() {
        EmailOTP otp = latest(user());
        otp.setAttemptCount(5);
        assertThrows(InvalidOtpException.class, () -> service.resetPassword(
                new ResetPasswordRequest(EMAIL, OTP, NEW_PASSWORD)));
        verifyNoInteractions(otpHashService, passwordEncoder, refreshTokenRepo);
    }
}