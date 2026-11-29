package com.cognexa.security;

import com.cognexa.shared.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * ВРЕМЕННО, ТОЛЬКО ДЛЯ РАЗРАБОТКИ: берёт userId из заголовка X-User-Id.
 * Без профиля local бин не создаётся, поэтому на сервере это не может заработать по ошибке.
 * TODO: заменить реализацией на основе токена после появления Auth и удалить этот класс.
 */
@Component
@Profile("local")
class LocalHeaderCurrentUser implements CurrentUser {

    private static final String HEADER = "X-User-Id";

    private final HttpServletRequest request;

    LocalHeaderCurrentUser(HttpServletRequest request) {
        this.request = request;
    }

    @Override
    public UUID id() {
        String value = request.getHeader(HEADER);
        if (value == null || value.isBlank()) {
            throw ApiException.unauthorized();
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException e) {
            throw ApiException.unauthorized();
        }
    }
}
