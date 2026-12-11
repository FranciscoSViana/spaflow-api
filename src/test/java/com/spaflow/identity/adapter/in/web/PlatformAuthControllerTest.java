package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class PlatformAuthControllerTest {

    private static final String BASE =
            "/api/v1/platform/auth";

    private static final String COOKIE =
            "spaflow_platform_refresh";

    private static final String RAW_TOKEN =
            "A".repeat(43);

    private static final String NEW_TOKEN =
            "B".repeat(43);

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    @Mock
    private IssuePlatformLoginSessionUseCase loginUseCase;

    @Mock
    private PlatformRefreshSessionUseCase refreshUseCase;

    @Mock
    private ClientIpResolver clientIpResolver;

    private MockMvc mvc;

    private ScopedAuthenticatedIdentity identity;

    @BeforeEach
    void setUp() {

        identity = ScopedAuthenticatedIdentity.platform(
                UUID.randomUUID(),
                "admin@example.test",
                "Administrador Global",
                AuthenticationRole.PLATFORM_OWNER
        );

        PlatformAuthController controller =
                new PlatformAuthController(
                        loginUseCase,
                        refreshUseCase,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        clientIpResolver
                );

        mvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(
                        new AuthExceptionHandler()
                )
                .build();
    }

    @Test
    void shouldLoginWithoutTenantId() throws Exception {

        prepareClientIp();

        when(loginUseCase.issue(
                eq("admin@example.test"),
                eq("SenhaTeste@2026"),
                any(SecurityRequestContext.class)
        )).thenReturn(
                createSession(RAW_TOKEN)
        );

        mvc.perform(
                        post(BASE + "/login")
                                .secure(true)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validCredentials())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.accessToken")
                                .value("access-token")
                )
                .andExpect(
                        jsonPath("$.tokenType")
                                .value("Bearer")
                )
                .andExpect(
                        jsonPath("$.userId")
                                .value(identity.userId().toString())
                )
                .andExpect(
                        jsonPath("$.context")
                                .value("PLATFORM")
                )
                .andExpect(
                        jsonPath("$.role")
                                .value("PLATFORM_OWNER")
                )
                .andExpect(
                        jsonPath("$.tenantId").doesNotExist()
                )
                .andExpect(
                        jsonPath("$.refreshToken").doesNotExist()
                )
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                containsString("no-store")
                        )
                )
                .andExpect(
                        cookie().value(COOKIE, RAW_TOKEN)
                )
                .andExpect(
                        cookie().httpOnly(COOKIE, true)
                )
                .andExpect(
                        cookie().secure(COOKIE, true)
                )
                .andExpect(
                        cookie().path(COOKIE, BASE)
                )
                .andExpect(
                        header().string(
                                HttpHeaders.SET_COOKIE,
                                containsString("SameSite=Strict")
                        )
                )
                .andExpect(
                        header().string(
                                HttpHeaders.SET_COOKIE,
                                not(containsString("Domain="))
                        )
                );
    }

    @Test
    void shouldRejectInvalidCredentials() throws Exception {

        prepareClientIp();

        when(loginUseCase.issue(
                anyString(),
                anyString(),
                any(SecurityRequestContext.class)
        )).thenThrow(
                new InvalidCredentialsException()
        );

        mvc.perform(
                        post(BASE + "/login")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validCredentials())
                )
                .andExpect(status().isUnauthorized())
                .andExpect(
                        header().doesNotExist(
                                HttpHeaders.SET_COOKIE
                        )
                );
    }

    @Test
    void shouldRejectBlankEmail() throws Exception {

        mvc.perform(
                        post(BASE + "/login")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                          "email": "",
                                          "password": "SenhaTeste@2026"
                                        }
                                        """)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loginUseCase);
    }

    @Test
    void shouldRejectBlankPassword() throws Exception {

        mvc.perform(
                        post(BASE + "/login")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                          "email": "admin@example.test",
                                          "password": ""
                                        }
                                        """)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(loginUseCase);
    }

    @Test
    void shouldRotatePlatformCookie() throws Exception {

        prepareClientIp();

        when(refreshUseCase.rotate(
                eq(RAW_TOKEN),
                any(SecurityRequestContext.class)
        )).thenReturn(
                createSession(NEW_TOKEN)
        );

        mvc.perform(
                        post(BASE + "/refresh")
                                .secure(true)
                                .cookie(
                                        new Cookie(
                                                COOKIE,
                                                RAW_TOKEN
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        cookie().value(
                                COOKIE,
                                NEW_TOKEN
                        )
                )
                .andExpect(
                        jsonPath("$.context")
                                .value("PLATFORM")
                )
                .andExpect(
                        jsonPath("$.refreshToken").doesNotExist()
                );
    }

    @Test
    void shouldIgnoreTenantCookie() throws Exception {

        prepareClientIp();

        when(refreshUseCase.rotate(
                isNull(),
                any(SecurityRequestContext.class)
        )).thenThrow(
                new InvalidRefreshSessionException()
        );

        mvc.perform(
                        post(BASE + "/refresh")
                                .cookie(
                                        new Cookie(
                                                "spaflow_refresh",
                                                RAW_TOKEN
                                        )
                                )
                )
                .andExpect(status().isUnauthorized());

        verify(refreshUseCase).rotate(
                isNull(),
                any(SecurityRequestContext.class)
        );
    }

    @Test
    void shouldExpirePlatformCookieOnLogout()
            throws Exception {

        prepareClientIp();

        mvc.perform(
                        post(BASE + "/logout")
                                .secure(true)
                                .cookie(
                                        new Cookie(
                                                COOKIE,
                                                RAW_TOKEN
                                        )
                                )
                )
                .andExpect(status().isNoContent())
                .andExpect(
                        cookie().value(COOKIE, "")
                )
                .andExpect(
                        cookie().maxAge(COOKIE, 0)
                )
                .andExpect(
                        cookie().path(COOKIE, BASE)
                )
                .andExpect(
                        cookie().httpOnly(COOKIE, true)
                )
                .andExpect(
                        cookie().secure(COOKIE, true)
                );

        verify(refreshUseCase).revoke(
                eq(RAW_TOKEN),
                any(SecurityRequestContext.class)
        );
    }

    private IssuedScopedSession createSession(
            String refreshToken
    ) {

        return new IssuedScopedSession(
                "access-token",
                refreshToken,
                identity,
                NOW.plusSeconds(3600)
        );
    }

    private void prepareClientIp() {

        when(clientIpResolver.resolve(any()))
                .thenReturn("192.0.2.10");
    }

    private String validCredentials() {

        return """
                {
                  "email": "admin@example.test",
                  "password": "SenhaTeste@2026"
                }
                """;
    }
}
