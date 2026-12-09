package com.example.blooddonation.security;

import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.service.PermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PermissionAuthorizationTest {
    private final PermissionService service = mock(PermissionService.class);
    private final PermissionAuthorization authorization = new PermissionAuthorization(service);
    private static final PermissionCode CODE = PermissionCode.ADMIN_MANAGE_USERS;

    private JwtAuthenticationToken token(String subject, String role) {
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "HS256")
                .subject(subject).claim("role", role).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private RequestAuthorizationContext context(String id) {
        return new RequestAuthorizationContext(new MockHttpServletRequest(), Map.of("id", id));
    }

    @Test void adminWithPermissionAllowed() {
        when(service.hasPermission(13, CODE)).thenReturn(true);
        assertTrue(authorization.require(CODE).authorize(() -> token("13", "ADMIN"), context("2")).isGranted());
    }

    @Test void adminWithoutPermissionDenied() {
        assertFalse(authorization.require(CODE).authorize(() -> token("13", "ADMIN"), context("2")).isGranted());
        verify(service).hasPermission(13, CODE);
    }

    @Test void wrongRoleDeniedWithoutQuery() {
        assertFalse(authorization.require(CODE).authorize(() -> token("57", "STAFF"), context("2")).isGranted());
        verifyNoInteractions(service);
    }

    @Test void ownerAllowedWithoutDirectPermission() {
        assertTrue(authorization.ownerOr(CODE).authorize(() -> token("57", "STAFF"), context("57")).isGranted());
        verifyNoInteractions(service);
    }

    @Test void unrelatedUserDenied() {
        assertFalse(authorization.ownerOr(CODE).authorize(() -> token("57", "USER"), context("58")).isGranted());
        verifyNoInteractions(service);
    }

    @Test void adminWithoutPermissionCannotReadOtherProfile() {
        assertFalse(authorization.ownerOr(CODE).authorize(() -> token("13", "ADMIN"), context("57")).isGranted());
    }

    @Test void anonymousDenied() {
        var anonymous = new AnonymousAuthenticationToken("key", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        assertFalse(authorization.require(CODE).authorize(() -> anonymous, context("2")).isGranted());
        verifyNoInteractions(service);
    }

    @Test void rejectsMalformedSubject() {
        assertFalse(authorization.require(CODE).authorize(() -> token("013", "ADMIN"), context("2")).isGranted());
        verifyNoInteractions(service);
    }

    @Test void checksLivePermissionOnEveryDecision() {
        when(service.hasPermission(13, CODE)).thenReturn(true, false);
        var manager = authorization.require(CODE);
        var auth = token("13", "ADMIN");
        assertTrue(manager.authorize(() -> auth, context("2")).isGranted());
        assertFalse(manager.authorize(() -> auth, context("2")).isGranted());
        verify(service, times(2)).hasPermission(13, CODE);
    }
}