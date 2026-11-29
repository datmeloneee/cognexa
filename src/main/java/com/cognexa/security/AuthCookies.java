package com.cognexa.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class AuthCookies {
    public static final String ACCESS_TOKEN = "cognexa_access";
    private final AuthProperties properties;

    public AuthCookies(AuthProperties properties) {
        this.properties = properties;
    }

    public void issue(HttpServletResponse response, String jwt) {
        write(response, jwt, properties.tokenTtl());
    }

    public void clear(HttpServletResponse response) {
        write(response, "", Duration.ZERO);
    }

    private void write(HttpServletResponse response, String value, Duration maxAge) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(ACCESS_TOKEN, value)
                .httpOnly(true).secure(properties.cookieSecure()).sameSite("Lax")
                .path("/").maxAge(maxAge).build().toString());
    }
}
