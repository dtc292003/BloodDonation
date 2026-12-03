package com.example.blooddonation.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.expression.WebExpressionAuthorizationManager;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http
    ) throws Exception {

        http
                .cors(Customizer.withDefaults())

                .csrf(AbstractHttpConfigurer::disable)

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .authorizeHttpRequests(auth -> auth

                        // ERROR DISPATCH
                        .dispatcherTypeMatchers(
                                DispatcherType.ERROR
                        ).permitAll()

                        // SWAGGER
                        .requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs",
                                "/v3/api-docs/**"
                        ).permitAll()

                        // AUTH - PUBLIC API
                        .requestMatchers(
                                HttpMethod.POST,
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

                        // ROLE
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/roles",
                                "/api/roles/{id}"
                        ).hasRole("ADMIN")

                        .requestMatchers(
                                "/api/roles/**"
                        ).denyAll()

                        // USER - ADMIN MANAGEMENT
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/users",
                                "/api/users/search"
                        ).hasRole("ADMIN")

                        .requestMatchers(
                                HttpMethod.PATCH,
                                "/api/users/{id}/status"
                        ).hasRole("ADMIN")

                        // USER - VIEW PROFILE
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/users/{id}"
                        ).access(
                                new WebExpressionAuthorizationManager(
                                        "isAuthenticated() and " +
                                                "(hasRole('ADMIN') or " +
                                                "#id == authentication.name)"
                                )
                        )

                        // USER - UPDATE OWN PROFILE
                        .requestMatchers(
                                HttpMethod.PUT,
                                "/api/users/{id}"
                        ).access(
                                new WebExpressionAuthorizationManager(
                                        "isAuthenticated() and " +
                                                "#id == authentication.name"
                                )
                        )

                        // Block remaining User APIs
                        .requestMatchers(
                                "/api/users/**"
                        ).denyAll()

                        // MEDICAL UNIT - tạm thời chỉ ADMIN.
                        // Module 02 sẽ thay bằng Permission + kiểm tra phạm vi.
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/medical-units/pending",
                                "/api/medical-units/{id}"
                        ).hasRole("ADMIN")

                        .requestMatchers(
                                HttpMethod.PATCH,
                                "/api/medical-units/{id}/approval"
                        ).hasRole("ADMIN")

                        .requestMatchers(
                                "/api/medical-units/**"
                        ).denyAll()

                        // Deny APIs without authorization rules
                        .anyRequest().denyAll()
                )

                // JWT RESOURCE SERVER
                .oauth2ResourceServer(oauth2 ->
                        oauth2.jwt(jwt ->
                                jwt.jwtAuthenticationConverter(
                                        jwtAuthenticationConverter()
                                )
                        )
                );

        return http.build();
    }

    // CONVERT JWT ROLE TO AUTHORITY
    @Bean
    public JwtAuthenticationConverter
    jwtAuthenticationConverter() {

        JwtGrantedAuthoritiesConverter rolesConverter =
                new JwtGrantedAuthoritiesConverter();

        rolesConverter.setAuthoritiesClaimName("role");

        rolesConverter.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter =
                new JwtAuthenticationConverter();

        converter.setJwtGrantedAuthoritiesConverter(
                rolesConverter
        );

        return converter;
    }

    // CORS CONFIGURATION
    @Bean
    public CorsConfigurationSource
    corsConfigurationSource() {

        CorsConfiguration config =
                new CorsConfiguration();

        config.setAllowedOrigins(
                List.of("http://localhost:5173")
        );

        config.setAllowedMethods(
                List.of(
                        "GET",
                        "POST",
                        "PUT",
                        "PATCH",
                        "DELETE",
                        "OPTIONS"
                )
        );

        config.setAllowedHeaders(
                List.of(
                        "Authorization",
                        "Content-Type"
                )
        );

        config.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/**", config);

        return source;
    }
}