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

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            PermissionAuthorization permissions
    ) throws Exception {

        AuthorizationManager<RequestAuthorizationContext> eventManagers =
                AuthorizationManagers.anyOf(
                        AuthorityAuthorizationManager.<RequestAuthorizationContext>hasRole("MEDICAL"),
                        permissions.require(PermissionCode.STAFF_MANAGE_EVENTS)
                );

        http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth

                        // ======================= ERROR DISPATCH =======================
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()

                        // ======================= SWAGGER =======================
                        .requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs",
                                "/v3/api-docs/**"
                        ).permitAll()

                        // ======================= AUTH - PUBLIC API =======================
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

                        // ======================= ROLE - danh mục quản trị tài khoản =======================
                        .requestMatchers(HttpMethod.GET,
                                "/api/roles",
                                "/api/roles/{id}"
                        ).access(permissions.require(PermissionCode.ADMIN_MANAGE_USERS))
                        .requestMatchers("/api/roles/**").denyAll()

                        // ======================= USER - ADMIN MANAGEMENT =======================
                        .requestMatchers(HttpMethod.GET,
                                "/api/users",
                                "/api/users/search"
                        ).access(permissions.require(PermissionCode.ADMIN_MANAGE_USERS))
                        .requestMatchers(HttpMethod.PATCH, "/api/users/{id}/status")
                        .access(permissions.require(PermissionCode.ADMIN_MANAGE_USERS))

                        // ======================= USER - SELF OR AUTHORIZED ADMIN =======================
                        .requestMatchers(HttpMethod.GET, "/api/users/{id}")
                        .access(permissions.ownerOr(PermissionCode.ADMIN_MANAGE_USERS))
                        .requestMatchers(HttpMethod.PUT, "/api/users/{id}")
                        .access(new WebExpressionAuthorizationManager(
                                "isAuthenticated() and #id == authentication.name"))
                        .requestMatchers("/api/users/**").denyAll()

                        // ======================= MEDICAL UNIT + PRIVATE DOCUMENTS =======================
                        .requestMatchers(HttpMethod.GET,
                                "/api/medical-units/pending",
                                "/api/medical-units/{id}",
                                "/api/medical-units/{id}/documents",
                                "/api/medical-units/documents/{key}/file"
                        ).access(permissions.require(PermissionCode.ADMIN_REVIEW_MEDICAL_UNITS))
                        .requestMatchers(HttpMethod.PATCH, "/api/medical-units/{id}/approval")
                        .access(permissions.require(PermissionCode.ADMIN_REVIEW_MEDICAL_UNITS))
                        .requestMatchers("/api/medical-units/**").denyAll()

                        // ======================= PERMISSION - SELF =======================
                        .requestMatchers(HttpMethod.GET, "/api/permissions/me").authenticated()

                        // ======================= PERMISSION - ADMIN DELEGATION =======================
                        .requestMatchers(HttpMethod.GET,
                                "/api/permissions/admin",
                                "/api/permissions/admins/{userId}"
                        ).access(permissions.require(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS))
                        .requestMatchers(HttpMethod.PUT, "/api/permissions/admins/{userId}/{code}")
                        .access(permissions.require(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS))
                        .requestMatchers(HttpMethod.DELETE, "/api/permissions/admins/{userId}/{code}")
                        .access(permissions.require(PermissionCode.ADMIN_MANAGE_ADMIN_PERMISSIONS))

                        // ======================= STAFF MANAGEMENT - Module 02.5 (scope enforced in service) =======================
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

                        // ======================= DONOR PROFILE - Module 03.1: chỉ hồ sơ chính chủ USER =======================
                        .requestMatchers(HttpMethod.POST, "/api/donor-profiles").hasRole("USER")
                        .requestMatchers(HttpMethod.GET, "/api/donor-profiles/me").hasRole("USER")
                        .requestMatchers(HttpMethod.PATCH, "/api/donor-profiles/me").hasRole("USER")
                        .requestMatchers("/api/donor-profiles/**").denyAll()

                        // ======================= Module 04: narrow HTTP method + path matches before fallback =======================
                        .requestMatchers(HttpMethod.GET,
                                "/api/donation_events/available",
                                "/api/donation_events/available/{eventId}"
                        ).hasRole("USER")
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
                        .requestMatchers(HttpMethod.GET, "/api/admin/donation-events/pending")
                        .access(permissions.require(PermissionCode.ADMIN_REVIEW_EVENTS))
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/admin/donation-events/{eventId}/approve",
                                "/api/admin/donation-events/{eventId}/reject"
                        ).access(permissions.require(PermissionCode.ADMIN_REVIEW_EVENTS))
                        .requestMatchers(HttpMethod.POST, "/api/event-registrations").hasRole("USER")
                        .requestMatchers(HttpMethod.GET, "/api/event-registrations/me").hasRole("USER")
                        .requestMatchers(HttpMethod.PATCH, "/api/event-registrations/{registrationId}/cancel")
                        .hasRole("USER")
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

                        // ======================= Module 05 — chỉ mở đúng HTTP method và endpoint =======================
                        .requestMatchers(HttpMethod.GET, "/api/health-screenings/queue")
                        .access(permissions.require(PermissionCode.STAFF_HEALTH_SCREENING))
                        .requestMatchers(HttpMethod.POST, "/api/health-screenings")
                        .access(permissions.require(PermissionCode.STAFF_HEALTH_SCREENING))
                        .requestMatchers(HttpMethod.GET, "/api/donation-records/queue")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_DONATIONS))
                        .requestMatchers(HttpMethod.POST, "/api/donation-records")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_DONATIONS))
                        .requestMatchers(HttpMethod.PATCH, "/api/donation-records/{donationId}/finish")
                        .access(permissions.require(PermissionCode.STAFF_RECORD_DONATIONS))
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
                        .requestMatchers(HttpMethod.GET,
                                "/api/donation-records/me",
                                "/api/blood-tests/me"
                        ).hasRole("USER")
                        .requestMatchers(
                                "/api/health-screenings/**",
                                "/api/donation-records/**",
                                "/api/blood-tests/**"
                        ).denyAll()

                        // ======================= FALLBACK =======================
                        .anyRequest().denyAll()
                )
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt ->
                        jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));

        return http.build();
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter rolesConverter = new JwtGrantedAuthoritiesConverter();
        rolesConverter.setAuthoritiesClaimName("role");
        rolesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(rolesConverter);
        return converter;
    }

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