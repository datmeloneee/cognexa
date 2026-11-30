package com.cognexa.auth;

import com.cognexa.dataaccess.repository.UserRepository;
import com.cognexa.security.AuthCookies;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AuthIntegrationTests {
    private static final String PASSWORD = "a-long-test-password";
    private static final String REGISTER = """
            {"username":"Alice","email":"Alice@example.com","password":"a-long-test-password"}
            """;

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtEncoder encoder;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        users.deleteAll();
    }

    @Test
    void registrationHashesPasswordAndAuthenticatesWithHttpOnlyCookie() throws Exception {
        var result = register();
        var user = users.findByEmailIgnoreCase("alice@example.com").orElseThrow();
        assertThat(user.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, user.getPasswordHash())).isTrue();
        assertThat(user.getGlobalRole()).isEqualTo("USER");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("password", "token");
        String cookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).contains("cognexa_access=", "HttpOnly", "Secure", "SameSite=Lax", "Path=/", "Max-Age=900");

        mvc.perform(get("/api/auth/me").cookie(accessCookie(result)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void loginAcceptsNormalizedEmailAndRejectsIncorrectCredentials() throws Exception {
        register();
        var login = mvc.perform(withCsrf(post("/api/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"ALICE@example.com","password":"a-long-test-password"}
                                """))
                .andExpect(status().isOk()).andReturn();
        mvc.perform(get("/api/auth/me").cookie(accessCookie(login))).andExpect(status().isOk());

        for (String email : List.of("alice@example.com", "missing@example.com")) {
            mvc.perform(withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\",\"password\":\"incorrect-password\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        }
    }

    @Test
    void registrationRejectsDuplicatesAndInvalidInput() throws Exception {
        register();
        for (String body : List.of(REGISTER,
                "{\"username\":\"ALICE\",\"email\":\"new@example.com\",\"password\":\"" + PASSWORD + "\"}",
                "{\"username\":\"bob\",\"email\":\"ALICE@example.com\",\"password\":\"" + PASSWORD + "\"}")) {
            mvc.perform(withCsrf(post("/api/auth/register")).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict());
        }
        mvc.perform(withCsrf(post("/api/auth/register")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"bob","email":"not-an-email","password":"short"}
                                """))
                .andExpect(status().isBadRequest());
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void csrfIsRequiredForRegistrationLoginLogoutAndMessages() throws Exception {
        for (String path : List.of("/api/auth/register", "/api/auth/login", "/api/auth/logout",
                "/api/channels/" + UUID.randomUUID() + "/messages")) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(REGISTER))
                    .andExpect(status().isForbidden());
        }
        var result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        Cookie csrf = result.getResponse().getCookie("cognexa_csrf");
        mvc.perform(post("/api/auth/register").cookie(csrf).header("X-XSRF-TOKEN", "wrong")
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER))
                .andExpect(status().isForbidden());

        // In particular, authenticating with a JWT cookie must never bypass CSRF checks.
        var authenticated = accessCookie(register());
        mvc.perform(post("/api/channels/" + UUID.randomUUID() + "/messages")
                        .cookie(authenticated).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"test\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void userHeaderAndAuthorizationHeaderCannotReplaceTheCookie() throws Exception {
        var registered = register();
        String jwt = accessCookie(registered).getValue();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + jwt))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/channels/" + UUID.randomUUID() + "/messages")
                        .header("X-User-Id", users.findAll().getFirst().getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTamperedAndWrongAudienceTokensAreRejected() throws Exception {
        var result = register();
        String subject = users.findAll().getFirst().getId().toString();
        String valid = accessCookie(result).getValue();
        int signature = valid.lastIndexOf('.') + 1;
        String tampered = valid.substring(0, signature)
                + (valid.charAt(signature) == 'A' ? 'B' : 'A') + valid.substring(signature + 1);
        for (String token : List.of(tampered,
                token(subject, "cognexa", "cognexa-api", Instant.now().minusSeconds(300)),
                token(subject, "wrong-issuer", "cognexa-api", Instant.now().plusSeconds(300)),
                token(subject, "cognexa", "wrong-audience", Instant.now().plusSeconds(300)),
                encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                        JwtClaimsSet.builder().issuer("cognexa").subject(subject).issuedAt(Instant.now())
                                .expiresAt(Instant.now().plusSeconds(300)).build())).getTokenValue(),
                encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                        JwtClaimsSet.builder().issuer("cognexa").subject(subject).issuedAt(Instant.now())
                                .audience(List.of("cognexa-api")).build())).getTokenValue(),
                token("not-a-uuid", "cognexa", "cognexa-api", Instant.now().plusSeconds(300)),
                token(UUID.randomUUID().toString(), "cognexa", "cognexa-api", Instant.now().plusSeconds(300)))) {
            mvc.perform(get("/api/auth/me").cookie(new Cookie(AuthCookies.ACCESS_TOKEN, token)))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void inactiveUserCannotLoginOrUsePreviouslyIssuedToken() throws Exception {
        var result = register();
        jdbc.update("update users set is_active = false where email = ?", "alice@example.com");
        mvc.perform(get("/api/auth/me").cookie(accessCookie(result))).andExpect(status().isUnauthorized());
        mvc.perform(withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"a-long-test-password"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutClearsCookieAndExpiredCookieDoesNotPreventLogin() throws Exception {
        register();
        var expired = new Cookie(AuthCookies.ACCESS_TOKEN,
                token(users.findAll().getFirst().getId().toString(), "cognexa", "cognexa-api",
                        Instant.now().minusSeconds(300)));
        mvc.perform(withCsrf(post("/api/auth/logout")).cookie(expired))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.containsString("cognexa_access=;")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(withCsrf(post("/api/auth/login")).cookie(expired).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"a-long-test-password"}
                                """))
                .andExpect(status().isOk());
    }

    @Test
    void unicodePasswordCannotExceedBcryptByteLimit() throws Exception {
        mvc.perform(withCsrf(post("/api/auth/register")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"email\":\"alice@example.com\",\"password\":\""
                                + "я".repeat(40) + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(users.count()).isZero();
    }

    @Test
    void authenticatedMessageRequestsReachExistingAccessChecks() throws Exception {
        Cookie jwt = accessCookie(register());
        String channel = "/api/channels/" + UUID.randomUUID() + "/messages";
        mvc.perform(get(channel).cookie(jwt)).andExpect(status().isNotFound());
        mvc.perform(withCsrf(post(channel)).cookie(jwt).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"test\"}"))
                .andExpect(status().isNotFound());
    }

    private MvcResult register() throws Exception {
        return mvc.perform(withCsrf(post("/api/auth/register"))
                        .contentType(MediaType.APPLICATION_JSON).content(REGISTER))
                .andExpect(status().isCreated()).andReturn();
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        var csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        String token = JsonPath.read(csrf.getContentAsString(), "$.token");
        return request.cookie(csrf.getCookie("cognexa_csrf")).header("X-XSRF-TOKEN", token);
    }

    private Cookie accessCookie(MvcResult result) {
        var cookie = result.getResponse().getCookie(AuthCookies.ACCESS_TOKEN);
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private String token(String subject, String issuer, String audience, Instant expiry) {
        var claims = JwtClaimsSet.builder().subject(subject).issuer(issuer).audience(List.of(audience))
                .issuedAt(expiry.minusSeconds(900)).expiresAt(expiry).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
