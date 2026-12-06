package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AuthControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-04T15:00:00Z");

    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final Duration REFRESH_TTL = Duration.ofDays(7);

    private static final String CLIENT_IP = "192.0.2.10";

    private static final String USER_AGENT = "SpaFlow-Security-Test/1.0";

    private static final SecurityRequestContext EXPECTED_CONTEXT =
            new SecurityRequestContext(
                    CLIENT_IP,
                    USER_AGENT
            );

    private MockMvc mockMvc;

    private IssueLoginSessionUseCase issueLoginSessionUseCase;
    private RotateRefreshTokenUseCase rotateRefreshTokenUseCase;
    private RevokeRefreshSessionUseCase revokeRefreshSessionUseCase;

    @BeforeEach
    void setUp() {

        issueLoginSessionUseCase = mock(IssueLoginSessionUseCase.class);

        rotateRefreshTokenUseCase = mock(RotateRefreshTokenUseCase.class);

        revokeRefreshSessionUseCase = mock(RevokeRefreshSessionUseCase.class);

        AuthController controller = new AuthController(
                issueLoginSessionUseCase,
                rotateRefreshTokenUseCase,
                revokeRefreshSessionUseCase,
                CLOCK,
                new ClientIpResolver()
        );

        LocalValidatorFactoryBean validator =
                new LocalValidatorFactoryBean();

        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setValidator(validator)
                .setControllerAdvice(new AuthExceptionHandler())
                .build();
    }

    @Test
    void shouldLoginSuccessfully() throws Exception {

        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();

        AuthenticatedIdentity identity =
                new AuthenticatedIdentity(
                        userId,
                        tenantId,
                        "usuario@spaflow.test",
                        "Usuário Teste",
                        TenantRole.TENANT_OWNER
                );

        IssuedLoginSession session =
                new IssuedLoginSession(
                        "access-token-teste",
                        "refresh-token-teste",
                        identity,
                        NOW.plus(REFRESH_TTL)
                );

        when(
                issueLoginSessionUseCase.issue(
                        any(LoginCommand.class),
                        any(SecurityRequestContext.class)
                )
        )
                .thenReturn(session);

        String request = """
                {
                    "email": "usuario@spaflow.test",
                    "password": "SenhaForte123!",
                    "tenantId": "%s"
                }
                """.formatted(tenantId);

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(securityRequest())
                                .contentType("application/json")
                                .content(request)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken")
                        .value("access-token-teste"))
                .andExpect(jsonPath("$.tokenType")
                        .value("Bearer"))
                .andExpect(jsonPath("$.userId")
                        .value(userId.toString()))
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantId.toString()))
                .andExpect(jsonPath("$.role")
                        .value("TENANT_OWNER"))
                .andExpect(jsonPath("$.refreshToken")
                        .doesNotExist())
                .andExpect(jsonPath("$.refreshExpiresAt")
                        .doesNotExist())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(cookie().value(
                        "spaflow_refresh",
                        "refresh-token-teste"
                ))
                .andExpect(cookie().maxAge(
                        "spaflow_refresh",
                        Math.toIntExact(REFRESH_TTL.toSeconds())
                ))
                .andExpect(cookie().path(
                        "spaflow_refresh",
                        "/api/v1/auth"
                ))
                .andExpect(header().string(
                        "Set-Cookie",
                        allOf(
                                containsString("HttpOnly"),
                                containsString("Secure"),
                                containsString("SameSite=Strict")
                        )
                ));

        verify(issueLoginSessionUseCase).issue(
                any(LoginCommand.class),
                eq(EXPECTED_CONTEXT)
        );
    }

    @Test
    void shouldReturnBadRequestWhenLoginDataIsInvalid()
            throws Exception {

        String request = """
                {
                    "email": "email-invalido",
                    "password": "",
                    "tenantId": null
                }
                """;

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .contentType("application/json")
                                .content(request)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(issueLoginSessionUseCase);
    }

    @Test
    void shouldReturnUnauthorizedWhenCredentialsAreInvalid()
            throws Exception {

        UUID tenantId = UUID.randomUUID();

        String request = """
                {
                    "email": "usuario@spaflow.test",
                    "password": "senha-incorreta",
                    "tenantId": "%s"
                }
                """.formatted(tenantId);

        when(
                issueLoginSessionUseCase.issue(
                        any(LoginCommand.class),
                        eq(EXPECTED_CONTEXT)
                )
        ).thenThrow(new InvalidCredentialsException());

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(securityRequest())
                                .contentType("application/json")
                                .content(request)
                )
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title")
                        .value("Não autorizado"))
                .andExpect(jsonPath("$.detail")
                        .value(
                                "Credenciais inválidas ou sessão expirada."
                        ));

        verify(issueLoginSessionUseCase).issue(
                any(LoginCommand.class),
                eq(EXPECTED_CONTEXT)
        );
    }

    @Test
    void shouldRejectInvalidRefreshToken() throws Exception {

        String invalidToken = "invalid-refresh-token";

        when(
                rotateRefreshTokenUseCase.rotate(
                        eq(invalidToken),
                        eq(EXPECTED_CONTEXT)
                )
        ).thenThrow(new InvalidRefreshSessionException());

        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                                .with(securityRequest())
                                .cookie(
                                        new Cookie(
                                                "spaflow_refresh",
                                                invalidToken
                                        )
                                )
                )
                .andExpect(status().isUnauthorized());

        verify(rotateRefreshTokenUseCase)
                .rotate(
                        eq(invalidToken),
                        eq(EXPECTED_CONTEXT)
                );

        verifyNoInteractions(
                issueLoginSessionUseCase,
                revokeRefreshSessionUseCase
        );
    }

    @Test
    void shouldAllowRepeatedLogout() throws Exception {

        String refreshToken = "example-refresh-token";

        for (int attempt = 0; attempt < 2; attempt++) {

            mockMvc.perform(
                            post("/api/v1/auth/logout")
                                    .with(securityRequest())
                                    .cookie(
                                            new Cookie(
                                                    "spaflow_refresh",
                                                    refreshToken
                                            )
                                    )
                    )
                    .andExpect(status().isNoContent())
                    .andExpect(header().string(
                            "Cache-Control",
                            "no-store"
                    ))
                    .andExpect(cookie().maxAge(
                            "spaflow_refresh",
                            0
                    ))
                    .andExpect(cookie().path(
                            "spaflow_refresh",
                            "/api/v1/auth"
                    ));
        }

        verify(
                revokeRefreshSessionUseCase,
                times(2)
        ).revoke(
                eq(refreshToken),
                eq(EXPECTED_CONTEXT)
        );

        verifyNoInteractions(
                issueLoginSessionUseCase,
                rotateRefreshTokenUseCase
        );
    }

    @Test
    void shouldRefreshWithCookieLimitedToEffectiveExpiration()
            throws Exception {

        String previousToken = "previous-refresh-token";

        String newRefreshToken = "new-refresh-token";

        String newAccessToken = "new-access-token";

        UUID userId = UUID.randomUUID();

        UUID tenantId = UUID.randomUUID();

        AuthenticatedIdentity identity =
                new AuthenticatedIdentity(
                        userId,
                        tenantId,
                        "usuario@spaflow.test",
                        "Usuário Teste",
                        TenantRole.TENANT_OWNER
                );

        // A família possui apenas duas horas restantes.
        Instant effectiveExpiration =
                NOW.plus(Duration.ofHours(2));

        RotatedRefreshToken rotated =
                new RotatedRefreshToken(
                        newAccessToken,
                        newRefreshToken,
                        identity,
                        effectiveExpiration
                );

        when(
                rotateRefreshTokenUseCase.rotate(
                        eq(previousToken),
                        eq(EXPECTED_CONTEXT)
                )
        ).thenReturn(rotated);

        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                                .with(securityRequest())
                                .cookie(
                                        new Cookie(
                                                "spaflow_refresh",
                                                previousToken
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken")
                        .value(newAccessToken))
                .andExpect(jsonPath("$.tokenType")
                        .value("Bearer"))
                .andExpect(jsonPath("$.userId")
                        .value(userId.toString()))
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantId.toString()))
                .andExpect(jsonPath("$.role")
                        .value("TENANT_OWNER"))
                .andExpect(jsonPath("$.refreshToken")
                        .doesNotExist())
                .andExpect(jsonPath("$.refreshExpiresAt")
                        .doesNotExist())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(cookie().value(
                        "spaflow_refresh",
                        newRefreshToken
                ))
                .andExpect(cookie().maxAge(
                        "spaflow_refresh",
                        7200
                ))
                .andExpect(cookie().path(
                        "spaflow_refresh",
                        "/api/v1/auth"
                ))
                .andExpect(header().string(
                        "Set-Cookie",
                        allOf(
                                containsString("HttpOnly"),
                                containsString("Secure"),
                                containsString("SameSite=Strict")
                        )
                ));

        verify(rotateRefreshTokenUseCase)
                .rotate(
                        eq(previousToken),
                        eq(EXPECTED_CONTEXT)
                );

        verifyNoInteractions(
                issueLoginSessionUseCase,
                revokeRefreshSessionUseCase
        );
    }

    private RequestPostProcessor securityRequest() {

        return request -> {

            request.setRemoteAddr(CLIENT_IP);

            request.addHeader(
                    HttpHeaders.USER_AGENT,
                    USER_AGENT
            );

            return request;
        };
    }
}
