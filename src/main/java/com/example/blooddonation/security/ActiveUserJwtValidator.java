package com.example.blooddonation.security;

import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.ApprovalStatus;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

@RequiredArgsConstructor
public class ActiveUserJwtValidator
        implements OAuth2TokenValidator<Jwt> {

    private final UserRepository userRepo;

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {

        // 1. Chỉ chấp nhận Access Token có thời hạn.
        // JwtConfig kiểm tra chữ ký, issuer và thời gian hợp lệ.
        if (jwt.getExpiresAt() == null
                || !"access".equals(jwt.getClaims().get("token_type"))) {
            return invalid();
        }

        // 2. Lấy UserID từ JWT subject
        Integer userId;

        try {
            userId = Integer.valueOf(jwt.getSubject());

            if (userId <= 0 || !userId.toString().equals(jwt.getSubject())) {
                return invalid();
            }

        } catch (NumberFormatException ex) {
            return invalid();
        }

        // 3. Kiểm tra tài khoản tồn tại
        Optional<User> optionalUser =
                userRepo.findByIdWithRole(userId);

        if (optionalUser.isEmpty()) {
            return invalid();
        }

        User user = optionalUser.get();

        // 4. Email phải được xác minh
        if (!Boolean.TRUE.equals(
                user.getEmailVerified()
        )) {
            return invalid();
        }

        // 5. Tài khoản phải ACTIVE
        if (user.getUserStatus() != UserStatus.ACTIVE) {
            return invalid();
        }

        // 6. Không cho phép sử dụng JWT
        // khi chưa hoàn thành đổi mật khẩu tạm
        if (user.isMustChangePassword()) {
            return invalid();
        }

        // 7. Kiểm tra Role hiện tại
        if (user.getRole() == null ||
                user.getRole().getRoleName() == null) {

            return invalid();
        }

        RoleName currentRole =
                user.getRole().getRoleName();

        Object tokenRole = jwt.getClaims().get("role");

        if (!currentRole.name().equals(tokenRole)) {
            return invalid();
        }

        // 8. Kiểm tra TokenVersion
        Object tokenVersionClaim =
                jwt.getClaim("token_version");

        if (!(tokenVersionClaim instanceof Number version)) {
            return invalid();
        }

        if (version.longValue() != user.getTokenVersion()
                || version.doubleValue() != user.getTokenVersion()) {
            return invalid();
        }

        // 9. Kiểm tra đơn vị y tế
        if (currentRole == RoleName.MEDICAL) {

            if (user.getMedicalUnit() == null ||
                    user.getMedicalUnit().getApprovalStatus()
                            != ApprovalStatus.APPROVED) {

                return invalid();
            }
        }

        // 10. JWT hợp lệ
        return OAuth2TokenValidatorResult.success();
    }

    // Trả về lỗi JWT không hợp lệ
    private OAuth2TokenValidatorResult invalid() {

        OAuth2Error error = new OAuth2Error(
                "invalid_token",
                "Access Token không còn hợp lệ",
                null
        );

        return OAuth2TokenValidatorResult.failure(error);
    }
}