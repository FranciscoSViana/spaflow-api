package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.AccessTokenPort;
import com.spaflow.identity.domain.model.TenantRole;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AuthControllerTest {

    private MockMvc mockMvc;

    private IssueLoginSessionUseCase issueLoginSessionUseCase;
    private RotateRefreshTokenUseCase rotateRefreshTokenUseCase;
    private RevokeRefreshSessionUseCase revokeRefreshSessionUseCase;
    private AccessTokenPort accessTokenPort;

    @BeforeEach
    void setUp() {

        issueLoginSessionUseCase =
                mock(IssueLoginSessionUseCase.class);

        rotateRefreshTokenUseCase =
                mock(RotateRefreshTokenUseCase.class);

        revokeRefreshSessionUseCase =
                mock(RevokeRefreshSessionUseCase.class);

        accessTokenPort =
                mock(AccessTokenPort.class);

        AuthController controller = new AuthController(
                issueLoginSessionUseCase,
                rotateRefreshTokenUseCase,
                revokeRefreshSessionUseCase,
                accessTokenPort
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
                        identity
                );

        when(issueLoginSessionUseCase.issue(any()))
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
                .andExpect(header().exists("Set-Cookie"))
                .andExpect(header().string(
                        "Set-Cookie",
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString("HttpOnly"),
                                org.hamcrest.Matchers.containsString("Secure"),
                                org.hamcrest.Matchers.containsString("SameSite=Strict")
                        )
                ));

        verify(issueLoginSessionUseCase).issue(any());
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

        when(issueLoginSessionUseCase.issue(any()))
                .thenThrow(
                        new InvalidCredentialsException()
                );

        mockMvc.perform(
                        post("/api/v1/auth/login")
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

        verify(issueLoginSessionUseCase).issue(any());
    }

    @Test
    void shouldRejectInvalidRefreshToken() throws Exception {

        String invalidToken = "invalid-refresh-token";

        when(rotateRefreshTokenUseCase.rotate(invalidToken))
                .thenThrow(new InvalidRefreshSessionException());

        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                                .cookie(
                                        new Cookie(
                                                "spaflow_refresh",
                                                invalidToken
                                        )
                                )
                )
                .andExpect(status().isUnauthorized());

        verify(rotateRefreshTokenUseCase)
                .rotate(invalidToken);
    }

    @Test
    void shouldAllowRepeatedLogout() throws Exception {

        String refreshToken = "example-refresh-token";

        for (int attempt = 0; attempt < 2; attempt++) {

            mockMvc.perform(
                            post("/api/v1/auth/logout")
                                    .cookie(
                                            new Cookie(
                                                    "spaflow_refresh",
                                                    refreshToken
                                            )
                                    )
                    )
                    .andExpect(status().isNoContent())
                    .andExpect(
                            cookie().maxAge(
                                    "spaflow_refresh",
                                    0
                            )
                    );
        }

        verify(
                revokeRefreshSessionUseCase,
                org.mockito.Mockito.times(2)
        ).revoke(refreshToken);
    }
}
