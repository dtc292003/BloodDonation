package com.example.blooddonation.service.impl;

import com.example.blooddonation.entity.RefreshToken;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.repository.RefreshTokenRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(7);

    private final RefreshTokenRepository refreshTokenRepo;
    private final UserRepository userRepo;

    // CẤP TOKEN

    @Override
    @Transactional
    public String issue(User user) {
        validateUser(user);
        return createAndSave(user);
    }

    // XOAY VÒNG TOKEN

    @Override
    @Transactional
    public RotationResult rotate(String rawToken) {

        // 1. Kiểm tra đầu vào
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadCredentialsException("Refresh Token không hợp lệ");
        }

        String tokenHash = hashToken(rawToken);

        // 2. Tìm chủ sở hữu token
        Integer ownerId = refreshTokenRepo.findOwnerIdByTokenHash(tokenHash)
                .orElseThrow(() -> new BadCredentialsException(
                        "Refresh Token không hợp lệ"));

        // 3. Khóa USER trước, rồi mới đọc token
        // Cùng thứ tự khóa với đổi mật khẩu và khóa tài khoản: USER trước token.
        User user = userRepo.findByIdForUpdate(ownerId)
                .orElseThrow(() -> new BadCredentialsException(
                        "Refresh Token không hợp lệ"));

        RefreshToken storedToken = refreshTokenRepo.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BadCredentialsException(
                        "Refresh Token không hợp lệ"));

        // 4. Kiểm tra token còn hiệu lực và đúng chủ
        Instant now = Instant.now();

        if (storedToken.getRevokedAt() != null
                || !storedToken.getExpiresAt().isAfter(now)) {
            throw new BadCredentialsException(
                    "Refresh Token đã hết hạn hoặc bị thu hồi");
        }

        if (!ownerId.equals(storedToken.getUser().getUserId())) {
            throw new BadCredentialsException("Refresh Token không hợp lệ");
        }

        validateUser(user);

        // 5. Thu hồi token cũ, cấp token mới
        storedToken.setRevokedAt(now);
        refreshTokenRepo.save(storedToken);

        String newRefreshToken = createAndSave(user);

        return new RotationResult(user, newRefreshToken);
    }

    // THU HỒI TOKEN (LOGOUT)

    @Override
    @Transactional
    public void revoke(String rawToken) {

        if (rawToken == null || rawToken.isBlank()) {
            return;
        }

        refreshTokenRepo.findByTokenHash(hashToken(rawToken))
                .ifPresent(storedToken -> {
                    if (storedToken.getRevokedAt() == null) {
                        storedToken.setRevokedAt(Instant.now());
                        refreshTokenRepo.save(storedToken);
                    }
                });
    }
    // HÀM HỖ TRỢ

    // Sinh token ngẫu nhiên và lưu bản băm vào DB
    private String createAndSave(User user) {

        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);

        String rawToken = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);

        Instant now = Instant.now();

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(user);
        refreshToken.setTokenHash(hashToken(rawToken));
        refreshToken.setCreatedAt(now);
        refreshToken.setExpiresAt(now.plus(REFRESH_TOKEN_LIFETIME));
        refreshToken.setRevokedAt(null);

        refreshTokenRepo.save(refreshToken);

        return rawToken;
    }

    // Băm SHA-256
    private String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Không hỗ trợ SHA-256", ex);
        }
    }

    // Kiểm tra trạng thái tài khoản
    private void validateUser(User user) {
        if (user == null
                || !Boolean.TRUE.equals(user.getEmailVerified())
                || user.getUserStatus() != UserStatus.ACTIVE
                || user.isMustChangePassword()
                || user.getRole() == null
                || user.getRole().getRoleName() == null) {
            throw new DisabledException(
                    "Tài khoản không được phép sử dụng Refresh Token");
        }
        if (!AccountOperationalPolicy.allows(user)) {
            throw new DisabledException(
                    "Đơn vị hoặc hồ sơ nhân sự không được phép hoạt động");
        }
    }
}