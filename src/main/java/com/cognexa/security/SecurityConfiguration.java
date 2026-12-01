package com.cognexa.security;

import com.cognexa.dataaccess.repository.UserRepository;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfiguration {
    @Bean
    SecretKey jwtSigningKey(AuthProperties properties) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(properties.jwtSecret());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("AUTH_JWT_SECRET must be a Base64-encoded random key");
        }
        if (bytes.length < 32) {
            throw new IllegalArgumentException("AUTH_JWT_SECRET must contain at least 32 random bytes");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key, AuthProperties properties) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> requiredClaims = jwt -> {
            if (jwt.getExpiresAt() == null || jwt.getIssuedAt() == null
                    || jwt.getAudience() == null || !jwt.getAudience().contains("cognexa-api")) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
            }
            return OAuth2TokenValidatorResult.success();
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.issuer()), requiredClaims));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    CookieCsrfTokenRepository csrfTokenRepository(AuthProperties properties) {
        var repository = new CookieCsrfTokenRepository();
        repository.setCookieName("cognexa_csrf");
        repository.setCookieCustomizer(cookie -> cookie.path("/").httpOnly(true)
                .secure(properties.cookieSecure()).sameSite("Lax"));
        return repository;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, CookieCsrfTokenRepository csrf,
                                            UserRepository users) throws Exception {
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .formLogin(form -> form.disable()).httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .csrf(config -> config.csrfTokenRepository(csrf)
                        // Resource Server normally skips CSRF for bearer tokens. Tokens in cookies
                        // are sent automatically by browsers, so that exception must not apply here.
                        .withObjectPostProcessor(new ObjectPostProcessor<CsrfFilter>() {
                            @Override
                            public <O extends CsrfFilter> O postProcess(O filter) {
                                filter.setRequireCsrfProtectionMatcher(CsrfFilter.DEFAULT_CSRF_MATCHER);
                                return filter;
                            }
                        }))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/index.html", "/assets/**", "/favicon.svg").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/logout").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, e) -> writeError(response, 401))
                        .accessDeniedHandler((request, response, e) -> writeError(response, 403)))
                .oauth2ResourceServer(oauth -> oauth
                        // Public auth routes remain usable even with an expired cookie.
                        .bearerTokenResolver(request -> {
                            if (Set.of("/api/auth/login", "/api/auth/register", "/api/auth/logout", "/api/auth/csrf")
                                    .contains(request.getRequestURI().substring(request.getContextPath().length()))
                                    || !request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/")) {
                                return null;
                            }
                            if (request.getCookies() == null) return null;
                            String token = null;
                            for (var cookie : request.getCookies()) {
                                if (AuthCookies.ACCESS_TOKEN.equals(cookie.getName())) {
                                    if (token != null) throw new OAuth2AuthenticationException("invalid_token");
                                    token = cookie.getValue();
                                }
                            }
                            return token;
                        })
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(token -> {
                            UUID id;
                            try {
                                id = UUID.fromString(token.getSubject());
                            } catch (IllegalArgumentException | NullPointerException e) {
                                throw new OAuth2AuthenticationException("invalid_token");
                            }
                            var user = users.findById(id).filter(u -> u.isActive())
                                    .orElseThrow(() -> new OAuth2AuthenticationException("invalid_token"));
                            return new JwtAuthenticationToken(token,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getGlobalRole())), id.toString());
                        }))
                        .authenticationEntryPoint((request, response, e) -> writeError(response, 401))
                        .accessDeniedHandler((request, response, e) -> writeError(response, 403)));
        return http.build();
    }

    private static void writeError(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        String title = status == 401 ? "Unauthorized" : "Forbidden";
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status + "}");
    }
}
