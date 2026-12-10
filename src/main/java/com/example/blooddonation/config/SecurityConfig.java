package com.example.blooddonation.config;

import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.security.PermissionAuthorization;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.expression.WebExpressionAuthorizationManager;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Cấu hình bảo mật toàn hệ thống: JWT stateless, phân quyền theo từng endpoint và CORS.
 *
 * Lưu ý quan trọng: Spring Security khớp các rule từ TRÊN XUỐNG DƯỚI và dùng rule đầu tiên khớp.
 * Vì vậy mỗi module mở các endpoint cụ thể trước, rồi mới chặn phần còn lại bằng denyAll().
 * Rule cụ thể phải luôn đứng trước rule denyAll() cùng tiền tố.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            PermissionAuthorization permissions
    ) throws Exception {

        // Quản lý sự kiện hiến máu: tài khoản MEDICAL hoặc nhân viên có quyền STAFF_MANAGE_EVENTS.
        AuthorizationManager<RequestAuthorizationContext> eventManagers =
                AuthorizationManagers.anyOf(
                        AuthorityAuthorizationManager.<RequestAuthorizationContext>hasRole("MEDICAL"),
                        permissions.require(PermissionCode.STAFF_MANAGE_EVENTS)
                );

        // Quản lý yêu cầu máu (Module 06): tài khoản MEDICAL hoặc nhân viên có quyền STAFF_MANAGE_BLOOD_REQUESTS.
        AuthorizationManager<RequestAuthorizationContext> requestManagers =
                AuthorizationManagers.anyOf(
                        AuthorityAuthorizationManager.<RequestAuthorizationContext>hasRole("MEDICAL"),
                        permissions.require(PermissionCode.STAFF_MANAGE_BLOOD_REQUESTS)
                );

        // Bên có thể thao tác trên yêu cầu máu: người dân (USER, chủ yêu cầu) hoặc bên quản lý ở trên.
        // Việc "đúng chủ yêu cầu / đúng cơ sở" được kiểm tra tiếp trong BloodRequestServiceImpl.
        AuthorizationManager<RequestAuthorizationContext> requestActors =
                AuthorizationManagers.anyOf(
                        AuthorityAuthorizationManager.<RequestAuthorizationContext>hasRole("USER"),
                        requestManagers
                );

        AuthorizationManager<RequestAuthorizationContext> contentManagers =
                AuthorizationManagers.anyOf(
                        AuthorityAuthorizationManager.<RequestAuthorizationContext>hasRole("MEDICAL"),
                        permissions.require(PermissionCode.ADMIN_MANAGE_CONTENT)
                );

        http
                // CORS dùng cấu hình ở bean corsConfigurationSource bên dưới.
                .cors(Customizer.withDefaults())
                // Tắt CSRF vì API dùng JWT trong header, không dùng cookie session.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth

                        // Cho phép trang lỗi (ERROR dispatch) để client nhận đúng mã lỗi thay vì luôn bị 403.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()

                        // Swagger UI và tài liệu OpenAPI: công khai.
                        .requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs",
                                "/v3/api-docs/**"
                        ).permitAll()

                        // Nhóm Auth: các API đăng ký, đăng nhập, quên mật khẩu... không cần token.
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/register",
                                "/api/auth/register-medical-with-document",
                                "/api/auth/verify-email",
                                "/api/auth/resend-otp",
                                "/api/auth/login",
                                "/api/auth/refresh",
                                "/api/auth/logout",
                                "/api/auth/forgot-password",
                                "/api/auth/reset-password",
                                "/api/auth/change-temporary-password"
                        ).permitAll()

                        // Nhóm Role: danh mục vai trò, chỉ admin có quyền quản lý người dùng được xem.
                        .requestMatchers(HttpMethod.GET,
                                "/api/roles",
                                "/api/roles/{id}"
                        ).access(permissions.require(PermissionCode.ADMIN_MANAGE_USERS))
                        .requestMatchers("/api/roles/**").denyAll()

                        // Nhóm User - quản trị: xem danh sách, tìm kiếm và đổi trạng thái tài khoản (cần ADMIN_MANAGE_USERS).
                        .requestMatchers(HttpMethod.GET,
                                "/api/users",
                                "/api/users/search"
                        ).access(permissions.require(PermissionCode.ADMIN_MANAGE_USERS))
                        .requestMatchers(HttpMethod.PATCH, "/api/users/{id}/status")
                        .access(permissions.require(PermissionCode.ADMIN_MANAGE_USERS))

                        // Nhóm User - cá nhân: xem hồ sơ của chính mình hoặc admin có quyền;
                        // chỉ được sửa hồ sơ của chính mình (id trên đường dẫn phải trùng subject của token).
                        .requestMatchers(HttpMethod.GET, "/api/users/{id}")
                        .access(permissions.ownerOr(PermissionCode.ADMIN_MANAGE_USERS))
                        .requestMatchers(HttpMethod.PUT, "/api/users/{id}")
                        .access(new WebExpressionAuthorizationManager(
                                "isAuthenticated() and #id == authentication.name"))
                        .requestMatchers("/api/users/**").denyAll()

                        // Nhóm cơ sở y tế và tài liệu riêng tư: chỉ admin có quyền duyệt cơ sở y tế.
                        .requestMatchers(HttpMethod.GET,
                                "/api/medical-units/pending",
                                "/api/medical-units/{id}",
                                "/api/medical-units/{id}/documents",
                                "/api/medical-units/documents/{key}/file"
                        ).access(permissions.require(PermissionCode.ADMIN_REVIEW_MEDICAL_UNITS))
                        .requestMatchers(HttpMethod.PATCH, "/api/medical-units/{id}/approval")
                        .access(permissions.require(PermissionCode.ADMIN_REVIEW_MEDICAL_UNITS))
                        .requestMatchers("/api/medical-units/**").denyAll()

                        // Nhóm Permission - cá nhân: mọi tài khoản đã đăng nhập được xem quyền của chính mình.
                        .requestMatchers(HttpMethod.GET, "/api/permissions/me").authenticated()

                        // Nhóm Permission - ủy quyền cho admin: cần quyền ADMIN_MANAGE_ADMIN_PERMISSIONS.
                        .requestMatchers(HttpMethod.GET,
                                "/api/permissions/admin",
                                "/api/permissions/admins/{userId}"
                        ).access(permissions.require(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS))
                        .requestMatchers(HttpMethod.PUT, "/api/permissions/admins/{userId}/{code}")
                        .access(permissions.require(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS))
                        .requestMatchers(HttpMethod.DELETE, "/api/permissions/admins/{userId}/{code}")
                        .access(permissions.require(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS))

                        // Module 02.5 - quản lý nhân viên: chỉ tài khoản MEDICAL;
                        // phạm vi "nhân viên thuộc đúng cơ sở của mình" được kiểm tra trong service.
                        .requestMatchers(HttpMethod.GET,
                                "/api/employees",
                                "/api/employees/{id}",
                                "/api/employees/{id}/permissions",
                                "/api/permissions/staff"
                        ).hasRole("MEDICAL")
                        .requestMatchers(HttpMethod.POST,
                                "/api/employees",
                                "/api/employees/{id}/temporary-password"
                        ).hasRole("MEDICAL")
                        .requestMatchers(HttpMethod.PUT,
                                "/api/employees/{id}",
                                "/api/employees/{id}/permissions"
                        ).hasRole("MEDICAL")
                        .requestMatchers(HttpMethod.PATCH, "/api/employees/{id}/status")
                        .hasRole("MEDICAL")
                        .requestMatchers("/api/employees/**", "/api/permissions/**").denyAll()

                        // Module 03.1 - hồ sơ người hiến: chỉ USER thao tác trên hồ sơ của chính mình.
                        .requestMatchers(HttpMethod.POST, "/api/donor-profiles").hasRole("USER")
                        .requestMatchers(HttpMethod.GET, "/api/donor-profiles/me").hasRole("USER")
                        .requestMatchers(HttpMethod.PATCH, "/api/donor-profiles/me").hasRole("USER")
                        .requestMatchers("/api/donor-profiles/**").denyAll()

                        // Module 04 - sự kiện hiến máu và đăng ký: mở đúng method + đường dẫn, phần còn lại bị chặn.
                        // Người hiến (USER) xem các sự kiện đang mở đăng ký.
                        .requestMatchers(HttpMethod.GET,
                                "/api/donation_events/available",
                                "/api/donation_events/available/{eventId}"
                        ).hasRole("USER")
                        // Bên quản lý sự kiện (MEDICAL hoặc nhân viên có quyền) xem và tạo sự kiện, khung giờ.
                        .requestMatchers(HttpMethod.GET,
                                "/api/donation_events/my-events",
                                "/api/donation_events/{eventId}",
                                "/api/donation-locations",
                                "/api/event-time-slots/event/{eventId}"
                        ).access(eventManagers)
                        .requestMatchers(HttpMethod.POST,
                                "/api/donation_events",
                                "/api/event-time-slots"
                        ).access(eventManagers)
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/donation_events/{eventId}",
                                "/api/donation_events/{eventId}/cancel",
                                "/api/event-time-slots/{slotId}",
                                "/api/event-time-slots/{slotId}/open",
                                "/api/event-time-slots/{slotId}/close"
                        ).access(eventManagers)
                        // Admin duyệt hoặc từ chối sự kiện.
                        .requestMatchers(HttpMethod.GET, "/api/admin/donation-events/pending")
                        .access(permissions.require(PermissionCode.ADMIN_REVIEW_EVENTS))
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/admin/donation-events/{eventId}/approve",
                                "/api/admin/donation-events/{eventId}/reject"
                        ).access(permissions.require(PermissionCode.ADMIN_REVIEW_EVENTS))
                        // Đăng ký sự kiện: USER đăng ký, xem và hủy đăng ký của mình.
                        .requestMatchers(HttpMethod.POST, "/api/event-registrations").hasRole("USER")
                        .requestMatchers(HttpMethod.GET, "/api/event-registrations/me").hasRole("USER")
                        .requestMatchers(HttpMethod.PATCH, "/api/event-registrations/{registrationId}/cancel")
                        .hasRole("USER")
                        // Nhân viên duyệt đăng ký và check-in người hiến tại sự kiện.
                        .requestMatchers(HttpMethod.GET, "/api/event-registrations/events/{eventId}")
                        .access(permissions.require(PermissionCode.STAFF_REVIEW_REGISTRATIONS))
                        .requestMatchers(HttpMethod.PATCH, "/api/event-registrations/{registrationId}/review")
                        .access(permissions.require(PermissionCode.STAFF_REVIEW_REGISTRATIONS))
                        .requestMatchers(HttpMethod.POST, "/api/event-registrations/check-in")
                        .access(permissions.require(PermissionCode.STAFF_CHECK_IN))
                        .requestMatchers(
                                "/api/donation_events/**",
                                "/api/donation-locations/**",
                                "/api/admin/donation-events/**",
                                "/api/event-time-slots/**",
                                "/api/event-registrations/**"
                        ).denyAll()

                        // Module 05 - sàng lọc, hiến máu, xét nghiệm: mở đúng method và endpoint.
                        // Sàng lọc nhánh đăng ký sự kiện (cần STAFF_HEALTH_SCREENING).
                        .requestMatchers(HttpMethod.GET, "/api/health-screenings/queue")
                        .access(permissions.require(PermissionCode.STAFF_HEALTH_SCREENING))
                        .requestMatchers(HttpMethod.POST, "/api/health-screenings")
                        .access(permissions.require(PermissionCode.STAFF_HEALTH_SCREENING))
                        // Ghi nhận lần hiến (cần STAFF_RECORD_DONATIONS).
                        .requestMatchers(HttpMethod.GET, "/api/donation-records/queue")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_DONATIONS))
                        .requestMatchers(HttpMethod.POST, "/api/donation-records")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_DONATIONS))
                        .requestMatchers(HttpMethod.PATCH, "/api/donation-records/{donationId}/finish")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_DONATIONS))
                        // Xét nghiệm máu: hàng đợi cho người lập phiếu hoặc người công bố;
                        // lập và sửa phiếu cần STAFF_RECORD_BLOOD_TESTS, công bố cần STAFF_PUBLISH_BLOOD_TESTS.
                        .requestMatchers(HttpMethod.GET, "/api/blood-tests/queue")
                        .access(AuthorizationManagers.anyOf(
                                permissions.require(PermissionCode.STAFF_RECORD_BLOOD_TESTS),
                                permissions.require(PermissionCode.STAFF_PUBLISH_BLOOD_TESTS)
                        ))
                        .requestMatchers(HttpMethod.POST, "/api/blood-tests/donations/{donationId}")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_BLOOD_TESTS))
                        .requestMatchers(HttpMethod.PUT, "/api/blood-tests/{testId}")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_BLOOD_TESTS))
                        .requestMatchers(HttpMethod.PATCH, "/api/blood-tests/{testId}/publish")
                        .access(permissions.require(PermissionCode.STAFF_PUBLISH_BLOOD_TESTS))
                        // Người hiến xem lịch sử hiến và kết quả xét nghiệm đã công bố của chính mình.
                        .requestMatchers(HttpMethod.GET,
                                "/api/donation-records/me",
                                "/api/blood-tests/me"
                        ).hasRole("USER")
                        // Sàng lọc nhánh match (Module 06): cũng cần STAFF_HEALTH_SCREENING.
                        .requestMatchers(HttpMethod.GET, "/api/health-screenings/matches/queue")
                        .access(permissions.require(PermissionCode.STAFF_HEALTH_SCREENING))
                        .requestMatchers(HttpMethod.POST, "/api/health-screenings/matches")
                        .access(permissions.require(PermissionCode.STAFF_HEALTH_SCREENING))
                        // Chặn mọi đường dẫn còn lại của Module 05. Rule này phải đứng sau tất cả rule mở ở trên.
                        .requestMatchers(
                                "/api/health-screenings/**",
                                "/api/donation-records/**",
                                "/api/blood-tests/**"
                        ).denyAll()

                        // Module 06 - yêu cầu máu và ghép nối người hiến.
                        // Chỉ USER: thông tin định danh, danh sách cơ sở, yêu cầu đang mở, match của tôi.
                        .requestMatchers(HttpMethod.GET,
                                "/api/blood-requests/identity",
                                "/api/blood-requests/units",
                                "/api/blood-requests/available",
                                "/api/matches/me"
                        ).hasRole("USER")
                        // USER (chủ yêu cầu) hoặc bên quản lý: xem yêu cầu, ứng viên và danh sách match.
                        // Quyền chi tiết (đúng chủ, đúng cơ sở) được kiểm tra trong service.
                        .requestMatchers(HttpMethod.GET,
                                "/api/blood-requests/me",
                                "/api/blood-requests/{requestId}",
                                "/api/blood-requests/{requestId}/candidates",
                                "/api/blood-requests/{requestId}/matches"
                        ).access(requestActors)
                        // Tạo yêu cầu và mời người hiến.
                        .requestMatchers(HttpMethod.POST,
                                "/api/blood-requests",
                                "/api/blood-requests/{requestId}/invitations"
                        ).access(requestActors)
                        // Ứng tuyển vào yêu cầu: chỉ USER (người hiến).
                        .requestMatchers(HttpMethod.POST, "/api/blood-requests/{requestId}/applications")
                        .hasRole("USER")
                        // Đóng yêu cầu, phản hồi và hủy match.
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/blood-requests/{requestId}/close",
                                "/api/matches/{matchId}/respond",
                                "/api/matches/{matchId}/cancel"
                        ).access(requestActors)
                        .requestMatchers("/api/blood-requests/**", "/api/matches/**").denyAll()

                        // Module 07: /manage phải đứng trước đường dẫn /{id}.
                        .requestMatchers(HttpMethod.GET, "/api/contents/manage", "/api/contents/manage/{id}")
                        .access(contentManagers)
                        .requestMatchers(HttpMethod.GET, "/api/contents", "/api/contents/{id}")
                        .hasAnyRole("USER", "MEDICAL", "STAFF", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/contents").access(contentManagers)
                        .requestMatchers(HttpMethod.PUT, "/api/contents/{id}").access(contentManagers)
                        .requestMatchers(HttpMethod.PATCH, "/api/contents/{id}/publish").access(contentManagers)
                        .requestMatchers(HttpMethod.PATCH, "/api/contents/{id}/hide")
                        .access(permissions.require(PermissionCode.ADMIN_MANAGE_CONTENT))
                        .requestMatchers("/api/contents/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/notifications", "/api/notifications/unread-count")
                        .hasAnyRole("USER", "MEDICAL", "STAFF", "ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/notifications/read-all", "/api/notifications/{id}/read")
                        .hasAnyRole("USER", "MEDICAL", "STAFF", "ADMIN")
                        .requestMatchers("/api/notifications/**").denyAll()

                        // Mặc định: mọi đường dẫn chưa được khai báo ở trên đều bị từ chối.
                        // Module 09: read-only reports; service verifies scope.
                        .requestMatchers(HttpMethod.GET, "/api/reports/admin/dashboard")
                        .access(permissions.require(PermissionCode.ADMIN_VIEW_REPORTS))
                        .requestMatchers(HttpMethod.GET, "/api/reports/medical/dashboard").hasRole("MEDICAL")
                        .requestMatchers("/api/reports/**").denyAll()

                        .anyRequest().denyAll()
                )
                // Xác thực bằng JWT; role lấy từ claim "role" qua jwtAuthenticationConverter.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt ->
                        jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));

        return http.build();
    }

    // Chuyển claim "role" trong JWT thành authority có tiền tố ROLE_ (ví dụ "USER" -> ROLE_USER),
    // để hasRole("USER") hoạt động đúng.
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter rolesConverter = new JwtGrantedAuthoritiesConverter();
        rolesConverter.setAuthoritiesClaimName("role");
        rolesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(rolesConverter);
        return converter;
    }

    // CORS: chỉ cho phép frontend chạy ở localhost:5173 (Vite dev server), không gửi cookie.
    // Khi deploy cần thêm domain frontend thật vào allowedOrigins.
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of("http://localhost:5173"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}