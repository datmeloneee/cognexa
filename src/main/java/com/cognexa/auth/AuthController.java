package com.cognexa.auth;

import com.cognexa.auth.dto.*;
import com.cognexa.dataaccess.entity.UserEntity;
import com.cognexa.security.AuthCookies;
import com.cognexa.security.CurrentUser;
import com.cognexa.security.JwtTokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService service;
    private final JwtTokenService tokens;
    private final AuthCookies cookies;
    private final CurrentUser currentUser;
    private final CookieCsrfTokenRepository csrf;

    public AuthController(AuthService service, JwtTokenService tokens, AuthCookies cookies,
                          CurrentUser currentUser, CookieCsrfTokenRepository csrf) {
        this.service = service;
        this.tokens = tokens;
        this.cookies = cookies;
        this.currentUser = currentUser;
        this.csrf = csrf;
    }

    @GetMapping("/csrf")
    public CsrfDto csrf(CsrfToken token) {
        return new CsrfDto(token.getHeaderName(), token.getToken());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserDto register(@Valid @RequestBody RegisterRequest body,
                            HttpServletRequest request, HttpServletResponse response) {
        return signIn(service.register(body), request, response);
    }

    @PostMapping("/login")
    public UserDto login(@Valid @RequestBody LoginRequest body,
                         HttpServletRequest request, HttpServletResponse response) {
        return signIn(service.login(body), request, response);
    }

    @GetMapping("/me")
    public UserDto me() {
        return UserDto.from(service.current(currentUser.id()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        cookies.clear(response);
        csrf.saveToken(null, request, response);
        SecurityContextHolder.clearContext();
    }

    private UserDto signIn(UserEntity user, HttpServletRequest request, HttpServletResponse response) {
        cookies.issue(response, tokens.issue(user));
        csrf.saveToken(null, request, response);
        return UserDto.from(user);
    }

    public record CsrfDto(String headerName, String token) {
    }
}
