package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.PasswordResetService;
import com.example.blooddonation.service.OtpGenerator;
import com.example.blooddonation.service.OtpHashService;
import com.example.blooddonation.service.PasswordResetMailEvent;

import com.example.blooddonation.dto.ForgotPasswordRequest;
import com.example.blooddonation.dto.ResetPasswordRequest;
import com.example.blooddonation.entity.EmailOTP;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.OtpPurpose;
import com.example.blooddonation.exception.InvalidOtpException;
import com.example.blooddonation.repository.EmailOTPRepository;
import com.example.blooddonation.repository.RefreshTokenRepository;
import com.example.blooddonation.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class PasswordResetServiceImpl implements PasswordResetService {

    private final UserRepository userRepo;
    private final EmailOTPRepository emailOtpRepo;
    private final RefreshTokenRepository refreshTokenRepo;
    private final OtpGenerator otpGenerator;
    private final OtpHashService otpHashService;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;

    // 1. Yêu cầu gửi OTP khôi phục mật khẩu
    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {

        String email = request.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        // Không tiết lộ email có tồn tại hay không
        User user = userRepo.findByEmailForUpdate(email)
                .orElse(null);

        if (user == null ||
                !Boolean.TRUE.equals(user.getEmailVerified()) || user.isMustChangePassword()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();

        // Giới hạn mỗi 60 giây mới được gửi OTP mới
        var latestOtp = emailOtpRepo
                .findFirstByUser_UserIdAndPurposeOrderByCreatedAtDescOtpIdDesc(
                        user.getUserId(),
                        OtpPurpose.PASSWORD_RESET
                );

        if (latestOtp.isPresent() &&
                latestOtp.get().getCreatedAt()
                        .plusSeconds(60).isAfter(now)) {
            return;
        }

        String rawOtp = otpGenerator.generateOtp();

        EmailOTP otp = new EmailOTP();
        otp.setUser(user);
        otp.setPurpose(OtpPurpose.PASSWORD_RESET);
        otp.setOtpHash(
                otpHashService.hash(
                        user.getUserId(),
                        OtpPurpose.PASSWORD_RESET,
                        rawOtp
                )
        );

        otp.setCreatedAt(now);
        otp.setExpiresAt(now.plusMinutes(5));
        otp.setAttemptCount(0);
        otp.setUsedAt(null);

        emailOtpRepo.save(otp);

        // Chỉ gửi email khi transaction đã commit
        eventPublisher.publishEvent(
                new PasswordResetMailEvent(email, rawOtp)
        );
    }

    // 2. Kiểm tra OTP và đặt mật khẩu mới
    @Override
    @Transactional(noRollbackFor = InvalidOtpException.class)
    public void resetPassword(ResetPasswordRequest request) {

        String email = request.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        // BCrypt giới hạn 72 byte UTF-8
        if (request.newPassword()
                .getBytes(StandardCharsets.UTF_8).length > 72) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Mật khẩu vượt quá giới hạn 72 byte"
            );
        }

        User user = userRepo.findByEmailForUpdate(email)
                .orElseThrow(() -> new InvalidOtpException(
                        "Email hoặc mã OTP không hợp lệ"
                ));

        if (!Boolean.TRUE.equals(user.getEmailVerified()) || user.isMustChangePassword()) {
            throw new InvalidOtpException(
                    "Email hoặc mã OTP không hợp lệ"
            );
        }

        // Chỉ kiểm tra OTP dành cho đặt lại mật khẩu
        EmailOTP otp = emailOtpRepo
                .findFirstByUser_UserIdAndPurposeOrderByCreatedAtDescOtpIdDesc(
                        user.getUserId(),
                        OtpPurpose.PASSWORD_RESET
                )
                .orElseThrow(() -> new InvalidOtpException(
                        "Email hoặc mã OTP không hợp lệ"
                ));

        LocalDateTime now = LocalDateTime.now();

        if (otp.getUsedAt() != null) {
            throw new InvalidOtpException(
                    "Mã OTP đã được sử dụng"
            );
        }

        if (!otp.getExpiresAt().isAfter(now)) {
            throw new InvalidOtpException(
                    "Mã OTP đã hết hạn"
            );
        }

        if (otp.getAttemptCount() >= 5) {
            throw new InvalidOtpException(
                    "Đã vượt quá 5 lần thử, vui lòng yêu cầu mã mới"
            );
        }

        String inputHash = otpHashService.hash(
                user.getUserId(),
                OtpPurpose.PASSWORD_RESET,
                request.otp()
        );

        boolean matched = MessageDigest.isEqual(
                Base64.getDecoder().decode(otp.getOtpHash()),
                Base64.getDecoder().decode(inputHash)
        );

        if (!matched) {

            otp.setAttemptCount(otp.getAttemptCount() + 1);

            emailOtpRepo.save(otp);

            throw new InvalidOtpException(
                    "Mã OTP không đúng"
            );
        }

        // OTP hợp lệ -> chỉ được dùng một lần
        otp.setUsedAt(now);
        emailOtpRepo.save(otp);

        // Cập nhật mật khẩu đã mã hóa
        user.setPasswordHash(
                passwordEncoder.encode(request.newPassword())
        );

        user.setUpdatedAt(now);

        // Vô hiệu hóa Access Token cũ
        user.setTokenVersion(
                user.getTokenVersion() + 1
        );

        userRepo.save(user);

        // Thu hồi toàn bộ Refresh Token
        refreshTokenRepo.revokeAllByUserId(
                user.getUserId(),
                Instant.now()
        );

        // Không thay đổi userStatus hoặc emailVerified
    }
}