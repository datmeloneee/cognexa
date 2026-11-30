package com.cognexa.auth;

import com.cognexa.auth.dto.LoginRequest;
import com.cognexa.auth.dto.RegisterRequest;
import com.cognexa.dataaccess.entity.UserEntity;
import com.cognexa.dataaccess.repository.UserRepository;
import com.cognexa.shared.web.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public UserEntity register(RegisterRequest request) {
        checkPasswordLength(request.password());
        String username = request.username().toLowerCase(Locale.ROOT);
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        if (users.existsByUsernameIgnoreCase(username) || users.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("Username or email is already registered");
        }
        try {
            return users.saveAndFlush(new UserEntity(username, email, passwords.encode(request.password())));
        } catch (DataIntegrityViolationException e) {
            // Also covers concurrent registration with the same normalized username/email.
            throw ApiException.conflict("Username or email is already registered");
        }
    }

    @Transactional(readOnly = true)
    public UserEntity login(LoginRequest request) {
        checkPasswordLength(request.password());
        var user = users.findByEmailIgnoreCase(request.email().strip());
        boolean valid = passwords.matches(request.password(), user.map(UserEntity::getPasswordHash).orElse(dummyHash));
        if (!valid || user.isEmpty() || !user.get().isActive()) {
            throw ApiException.unauthorized();
        }
        return user.get();
    }

    @Transactional(readOnly = true)
    public UserEntity current(UUID id) {
        return users.findById(id).filter(UserEntity::isActive).orElseThrow(ApiException::unauthorized);
    }

    private static void checkPasswordLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw ApiException.badRequest("Password must not exceed 72 UTF-8 bytes");
        }
    }
}
