package com.cognexa.security;

import java.util.UUID;

/** Текущий пользователь запроса. После появления Auth заменяется реализацией на основе токена. */
public interface CurrentUser {

    /** @throws com.cognexa.shared.web.ApiException 401, если пользователь не определён */
    UUID id();
}
