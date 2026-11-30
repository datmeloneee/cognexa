package com.cognexa.security;

import java.util.UUID;

/** Текущий пользователь, прошедший аутентификацию. */
public interface CurrentUser {

    /** @throws com.cognexa.shared.web.ApiException 401, если пользователь не определён */
    UUID id();
}
