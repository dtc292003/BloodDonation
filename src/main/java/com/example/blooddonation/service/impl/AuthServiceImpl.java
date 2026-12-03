package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.*;
import com.example.blooddonation.enums.ApprovalStatus;
import com.example.blooddonation.repository.RefreshTokenRepository;
import java.time.Instant;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.Role;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.exception.DuplicateResourceException;
import com.example.blooddonation.repository.RoleRepository;
import com.example.blooddonation.repository.UserRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder passwordEncoder;
    private final EmailOtpService emailOtpService;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenRepository refreshTokenRepo;
    @Override
    @Transactional
    public RegisterResponse register(RegisterRequest request) {

        // 1. Kiểm tra loại tài khoản
        if (request.roleName() != RoleName.USER) {
            throw new IllegalArgumentException(
                    "Hiện tại chỉ hỗ trợ đăng ký USER"
            );
        }

        // 2. Chuẩn hóa email
        String email = request.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        // 3. Kiểm tra email trùng
        if (userRepo.existsByEmail(email)) {
            throw new DuplicateResourceException(
                    "Email " + email + " đã được sử dụng"
            );
        }

        // 4. Kiểm tra giới hạn BCrypt
        if (request.password().getBytes(
                StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(
                    "Mật khẩu không được vượt quá 72 byte"
            );
        }

        // 5. Lấy Role USER từ database
        Role role = roleRepo.findByRoleName(RoleName.USER)
                .orElseThrow(() -> new IllegalStateException(
                        "Hệ thống chưa được cấu hình Role USER"
                ));

        // 6. Tạo User
        User user = new User();

        user.setFullName(request.fullName().trim());
        user.setEmail(email);

        // Băm mật khẩu trước khi lưu
        user.setPasswordHash(
                passwordEncoder.encode(request.password())
        );

        user.setPhoneNumber(request.phoneNumber());
        user.setDateOfBirth(request.dateOfBirth());
        user.setGender(request.gender());
        user.setAddress(request.address());

        user.setRole(role);
        user.setEmailVerified(false);
        user.setUserStatus(UserStatus.PENDING_EMAIL);
        user.setCreatedAt(LocalDateTime.now());

        // 7. Lưu MySQL
        User savedUser = userRepo.save(user);
        emailOtpService.createAndSendOtp(savedUser.getUserId());

        return new RegisterResponse(
                savedUser.getUserId(),
                savedUser.getFullName(),
                savedUser.getEmail(),
                savedUser.getRole().getRoleName(),
                savedUser.getUserStatus(),
                "Đăng ký thành công, cần xác minh email"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public User authenticateUser(LoginRequest request) {
        User user = findAndCheckCredentials(request, false);
        validateNormalLogin(user);
        return user;
    }

    private User findAndCheckCredentials(LoginRequest request, boolean forUpdate) {
        String email = normalizeEmail(request.email());
        User user = (forUpdate ? userRepo.findByEmailForUpdate(email)
                : userRepo.findByEmail(email))
                .orElseThrow(() -> new BadCredentialsException(
                        "Email hoặc mật khẩu không đúng"));
        checkPassword(user, request.password());
        return user;
    }

    private void checkPassword(User user, String password) {
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72
                || user.getPasswordHash() == null
                || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BadCredentialsException("Email hoặc mật khẩu không đúng");
        }
    }

    private void validateNormalLogin(User user) {
        if (user.getUserStatus() == UserStatus.LOCKED) {
            throw new LockedException("Tài khoản đã bị khóa");
        }
        if (user.isMustChangePassword()
                || !Boolean.TRUE.equals(user.getEmailVerified())
                || user.getUserStatus() != UserStatus.ACTIVE
                || user.getRole() == null
                || user.getRole().getRoleName() == null) {
            throw new DisabledException("Tài khoản chưa được phép đăng nhập");
        }
        if (user.getRole().getRoleName() == RoleName.MEDICAL
                && (user.getMedicalUnit() == null
                || user.getMedicalUnit().getApprovalStatus() != ApprovalStatus.APPROVED)) {
            throw new DisabledException("Đơn vị y tế chưa được cấp phép hoạt động");
        }
    }

    private void validateTemporaryLogin(User user) {
        if (user.getUserStatus() == UserStatus.LOCKED) {
            throw new LockedException("Tài khoản đã bị khóa");
        }
        if (user.getRole() == null || user.getRole().getRoleName() != RoleName.STAFF
                || !user.isMustChangePassword()
                || user.getUserStatus() != UserStatus.PENDING_EMAIL
                || Boolean.TRUE.equals(user.getEmailVerified())) {
            throw new DisabledException("Tài khoản không đủ điều kiện đổi mật khẩu tạm");
        }
        if (user.getTemporaryPasswordExpiresAt() == null
                || !user.getTemporaryPasswordExpiresAt().isAfter(LocalDateTime.now())) {
            throw new DisabledException("Mật khẩu tạm đã hết hạn, liên hệ quản lý để được cấp lại");
        }
        // Kiểm tra Employee/MedicalUnit thực tế sẽ bổ sung ở module Employee/Security.
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    @Transactional
    public LoginResponse login(LoginRequest request) {
        User user = findAndCheckCredentials(request, true);

        if (user.isMustChangePassword()) {
            validateTemporaryLogin(user);
            // Chỉ báo cho frontend biết cần đổi mật khẩu. KHÔNG cấp token.
            return new LoginResponse(null, null, null, 0L,
                    user.getUserId(), user.getFullName(), user.getEmail(),
                    user.getRole().getRoleName().name(), true);
        }

        validateNormalLogin(user);
        user.setLastLoginAt(LocalDateTime.now());
        userRepo.save(user);

        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = refreshTokenService.issue(user);
        return new LoginResponse(accessToken, refreshToken, "Bearer",
                jwtService.getAccessTokenLifetimeSeconds(), user.getUserId(),
                user.getFullName(), user.getEmail(), user.getRole().getRoleName().name(), false);
    }

    @Override
    @Transactional
    public void changeTemporaryPassword(ChangeTemporaryPasswordRequest request) {
        // Khóa dòng User để tránh hai yêu cầu đổi mật khẩu tạm đồng thời.
        User user = userRepo.findByEmailForUpdate(normalizeEmail(request.email()))
                .orElseThrow(() -> new BadCredentialsException("Email hoặc mật khẩu không đúng"));
        checkPassword(user, request.temporaryPassword());
        validateTemporaryLogin(user);

        String newPassword = request.newPassword();
        if (newPassword == null || newPassword.isBlank()
                || newPassword.length() < 8 || newPassword.length() > 64
                || newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Mật khẩu mới phải từ 8 đến 64 ký tự và tối đa 72 byte");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("Mật khẩu mới phải khác mật khẩu tạm");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        user.setTemporaryPasswordExpiresAt(null);
        user.setEmailVerified(true);
        user.setUserStatus(UserStatus.ACTIVE);
        user.setUpdatedAt(LocalDateTime.now());
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepo.save(user);
        refreshTokenRepo.revokeAllByUserId(user.getUserId(), Instant.now());
        // Không tự cấp token: nhân viên đăng nhập lại với mật khẩu mới.
    }

    @Override
    @Transactional
    public LoginResponse refresh(RefreshTokenRequest request) {

        // 1. Kiểm tra và xoay vòng Refresh Token
        RefreshTokenService.RotationResult result =
                refreshTokenService.rotate(request.refreshToken());

        User user = result.user();
        validateNormalLogin(user);

        // 2. Tạo JWT Access Token mới
        String accessToken =
                jwtService.generateAccessToken(user);

        // 3. Trả về cặp Token mới
        return new LoginResponse(
                accessToken,
                result.refreshToken(),
                "Bearer",
                jwtService.getAccessTokenLifetimeSeconds(),
                user.getUserId(),
                user.getFullName(),
                user.getEmail(),
                user.getRole().getRoleName().name()
        );
    }

    @Override
    @Transactional
    public void logout(RefreshTokenRequest request) {

        // Thu hồi Refresh Token hiện tại
        refreshTokenService.revoke(request.refreshToken());
    }

}