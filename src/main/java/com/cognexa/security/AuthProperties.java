package com.cognexa.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("app.auth")
public record AuthProperties(@NotBlank String jwtSecret, @NotBlank String issuer,
                             @NotNull Duration tokenTtl, boolean cookieSecure) {
    public AuthProperties {
        if (tokenTtl != null && (tokenTtl.isNegative() || tokenTtl.toSeconds() < 1
                || tokenTtl.compareTo(Duration.ofHours(1)) > 0)) {
            throw new IllegalArgumentException("JWT lifetime must be between 1 second and 1 hour");
        }
    }
}
