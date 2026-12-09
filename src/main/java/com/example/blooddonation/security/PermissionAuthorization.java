package com.example.blooddonation.security;

import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.service.PermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PermissionAuthorization {
    private final PermissionService permissionService;

    public AuthorizationManager<RequestAuthorizationContext> require(PermissionCode code) {
        return (authentication, context) -> new AuthorizationDecision(
                allowed(authentication.get(), code));
    }

    // Chỉ chủ hồ sơ hoặc người có quyền quản lý tài khoản được xem.
    public AuthorizationManager<RequestAuthorizationContext> ownerOr(PermissionCode code) {
        return (authentication, context) -> {
            Authentication auth = authentication.get();
            Integer id = userId(auth);
            if (id == null) return new AuthorizationDecision(false);
            String targetId = context.getVariables().get("id");
            return new AuthorizationDecision(id.toString().equals(targetId)
                    || allowed(auth, code));
        };
    }

    private boolean allowed(Authentication auth, PermissionCode code) {
        Integer id = userId(auth);
        if (id == null || code == null) return false;
        String expected = "ROLE_" + code.getAllowedRole().name();
        if (auth.getAuthorities().stream().noneMatch(a -> expected.equals(a.getAuthority()))) {
            return false;
        }
        // Role trong DB và trạng thái hoạt động cũng được kiểm tra lại tại service.
        return permissionService.hasPermission(id, code);
    }

    private Integer userId(Authentication auth) {
        if (!(auth instanceof JwtAuthenticationToken jwt) || !auth.isAuthenticated()) return null;
        try {
            String subject = jwt.getToken().getSubject();
            int id = Integer.parseInt(subject);
            return id > 0 && Integer.toString(id).equals(subject) ? id : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}