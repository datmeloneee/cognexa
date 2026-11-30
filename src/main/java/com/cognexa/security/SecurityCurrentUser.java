package com.cognexa.security;

import com.cognexa.shared.web.ApiException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class SecurityCurrentUser implements CurrentUser {
    @Override
    public UUID id() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token) || !token.isAuthenticated()) {
            throw ApiException.unauthorized();
        }
        return UUID.fromString(token.getName());
    }
}
