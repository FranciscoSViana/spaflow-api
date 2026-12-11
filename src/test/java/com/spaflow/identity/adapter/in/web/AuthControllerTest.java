package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AuthControllerTest {

    private static final Instant NOW =
            Instant.parse("2026-12-04T15:00:00Z");

    private static final Clock CLOCK =
            Clock.fixed(NOW, ZoneOffset.UTC);

    private static final Duration REFRESH_TTL =
            Duration.ofDays(7);

    private static final String CLIENT_IP =
            "192.0.2.10";

    private static final String USER_AGENT =
            "SpaFlow-Security-Test/1.0";

    private static final String EMAIL =
            "usuario@spaflow.test";

    private static final String PASSWORD =
            "SenhaForte123!";

    private static final String SELECTION_TOKEN =
            "A".repeat(43);

    private static final String AUTH =
            "/api/v1/auth";

    private static final String REFRESH_COOKIE =
            "spaflow_refresh";

    private static final SecurityRequestContext EXPECTED_CONTEXT =
            new SecurityRequestContext(
                    CLIENT_IP,
                    USER_AGENT
            );

    private MockMvc mockMvc;

    private TenantLoginUseCase tenantLoginUseCase;

    private RotateRefreshTokenUseCase rotateRefreshTokenUseCase;

    private RevokeRefreshSessionUseCase revokeRefreshSessionUseCase;

    private RateLimitService rateLimitService;

    private UUID userId;

    private UUID tenantId;

    private UUID secondTenantId;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        secondTenantId = UUID.randomUUID();

        tenantLoginUseCase =
                mock(TenantLoginUseCase.class);

        rotateRefreshTokenUseCase =
                mock(RotateRefreshTokenUseCase.class);

        revokeRefreshSessionUseCase =
                mock(RevokeRefreshSessionUseCase.class);

        rateLimitService =
                mock(RateLimitService.class);

        AuthController controller =
                new AuthController(
                        tenantLoginUseCase,
                        rotateRefreshTokenUseCase,
                        revokeRefreshSessionUseCase,
                        CLOCK,
                        new ClientIpResolver(),
                        rateLimitService
                );

        LocalValidatorFactoryBean validator =
                new LocalValidatorFactoryBean();

        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setValidator(validator)
                .setControllerAdvice(
                        new AuthExceptionHandler()
                )
                .build();
    }

    @Test
    void shouldLoginSuccessfully() throws Exception {

        when(
                tenantLoginUseCase.login(
                        EMAIL,
                        PASSWORD,
                        tenantId,
                        EXPECTED_CONTEXT
                )
        ).thenReturn(
                new TenantLoginResult.Authenticated(
                        session()
                )
        );

        ResultActions result = performLogin(
                """
                        {
                            "email": "%s",
                            "password": "%s",
                            "tenantId": "%s"
                        }
                        """.formatted(
                        EMAIL,
                        PASSWORD,
                        tenantId
                )
        );

        assertAuthenticatedResponse(result);

        verify(tenantLoginUseCase).login(
                EMAIL,
                PASSWORD,
                tenantId,
                EXPECTED_CONTEXT
        );

        verifyNoInteractions(
                rotateRefreshTokenUseCase,
                revokeRefreshSessionUseCase
        );
    }

    @Test
    void shouldLoginWithoutTenantId() throws Exception {

        when(
                tenantLoginUseCase.login(
                        EMAIL,
                        PASSWORD,
                        null,
                        EXPECTED_CONTEXT
                )
        ).thenReturn(
                new TenantLoginResult.Authenticated(
                        session()
                )
        );

        assertAuthenticatedResponse(
                performLogin(credentials())
        );

        verify(tenantLoginUseCase).login(
                EMAIL,
                PASSWORD,
                null,
                EXPECTED_CONTEXT
        );
    }

    @Test
    void shouldReturnSelectionWhenMultipleTenantsAreEligible()
            throws Exception {

        Instant expiresAt =
                NOW.plusSeconds(300);

        when(
                tenantLoginUseCase.login(
                        EMAIL,
                        PASSWORD,
                        null,
                        EXPECTED_CONTEXT
                )
        ).thenReturn(
                new TenantLoginResult.SelectionRequired(
                        SELECTION_TOKEN,
                        expiresAt,
                        List.of(
                                new EligibleTenant(
                                        tenantId,
                                        "Spa A",
                                        "spa-a",
                                        TenantRole.TENANT_OWNER
                                ),
                                new EligibleTenant(
                                        secondTenantId,
                                        "Spa B",
                                        "spa-b",
                                        TenantRole.TENANT_ADMIN
                                )
                        )
                )
        );

        performLogin(credentials())
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("TENANT_SELECTION_REQUIRED")
                )
                .andExpect(
                        jsonPath("$.selectionToken")
                                .value(SELECTION_TOKEN)
                )
                .andExpect(
                        jsonPath("$.expiresAt").exists()
                )
                .andExpect(
                        jsonPath("$.tenants.length()").value(2)
                )
                .andExpect(
                        jsonPath("$.tenants[0].tenantId")
                                .value(tenantId.toString())
                )
                .andExpect(
                        jsonPath("$.tenants[0].name")
                                .value("Spa A")
                )
                .andExpect(
                        jsonPath("$.tenants[0].slug")
                                .value("spa-a")
                )
                .andExpect(
                        jsonPath("$.tenants[0].role")
                                .value("TENANT_OWNER")
                )
                .andExpect(
                        jsonPath("$.tenants[1].tenantId")
                                .value(secondTenantId.toString())
                )
                .andExpect(
                        jsonPath("$.tenants[1].role")
                                .value("TENANT_ADMIN")
                )
                .andExpect(
                        jsonPath("$.accessToken").doesNotExist()
                )
                .andExpect(
                        jsonPath("$.refreshToken").doesNotExist()
                )
                .andExpect(
                        cookie().doesNotExist(REFRESH_COOKIE)
                )
                .andExpect(
                        header().doesNotExist(HttpHeaders.SET_COOKIE)
                )
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );

        verify(tenantLoginUseCase).login(
                EMAIL,
                PASSWORD,
                null,
                EXPECTED_CONTEXT
        );

        verifyNoInteractions(
                rotateRefreshTokenUseCase,
                revokeRefreshSessionUseCase
        );
    }

    @Test
    void shouldSelectAuthorizedTenant() throws Exception {

        when(
                tenantLoginUseCase.selectTenant(
                        SELECTION_TOKEN,
                        tenantId,
                        EXPECTED_CONTEXT
                )
        ).thenReturn(session());

        assertAuthenticatedResponse(
                performSelection(
                        SELECTION_TOKEN,
                        tenantId
                )
        );

        var ordered = inOrder(
                rateLimitService,
                tenantLoginUseCase
        );

        ordered.verify(rateLimitService).enforce(
                "TENANT_LOGIN_IP",
                CLIENT_IP
        );

        ordered.verify(tenantLoginUseCase).selectTenant(
                SELECTION_TOKEN,
                tenantId,
                EXPECTED_CONTEXT
        );
    }

    @Test
    void shouldRejectUnauthorizedTenantSelection()
            throws Exception {

        when(
                tenantLoginUseCase.selectTenant(
                        SELECTION_TOKEN,
                        tenantId,
                        EXPECTED_CONTEXT
                )
        ).thenThrow(
                new InvalidCredentialsException()
        );

        performSelection(
                SELECTION_TOKEN,
                tenantId
        )
                .andExpect(status().isUnauthorized())
                .andExpect(
                        jsonPath("$.accessToken").doesNotExist()
                )
                .andExpect(
                        cookie().doesNotExist(REFRESH_COOKIE)
                );

        verify(rateLimitService).enforce(
                "TENANT_LOGIN_IP",
                CLIENT_IP
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "invalid-token",
            "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
    })
    void shouldRejectMalformedSelectionToken(
            String token
    ) throws Exception {

        performSelection(token, tenantId)
                .andExpect(status().isBadRequest());

        verifyNoInteractions(
                tenantLoginUseCase,
                rateLimitService
        );
    }

    @Test
    void shouldRejectSelectionWithoutTenantId()
            throws Exception {

        mockMvc.perform(
                        post(AUTH + "/select-tenant")
                                .with(securityRequest())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        """
                                                {
                                                    "selectionToken": "%s"
                                                }
                                                """.formatted(SELECTION_TOKEN)
                                )
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(
                tenantLoginUseCase,
                rateLimitService
        );
    }

    @Test
    void shouldRejectSelectionWithoutToken()
            throws Exception {

        mockMvc.perform(
                        post(AUTH + "/select-tenant")
                                .with(securityRequest())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        """
                                                {
                                                    "tenantId": "%s"
                                                }
                                                """.formatted(tenantId)
                                )
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(
                tenantLoginUseCase,
                rateLimitService
        );
    }

    @Test
    void shouldReturnBadRequestWhenLoginDataIsInvalid()
            throws Exception {

        performLogin(
                """
                        {
                            "email": "email-invalido",
                            "password": "",
                            "tenantId": null
                        }
                        """
        ).andExpect(status().isBadRequest());

        verifyNoInteractions(tenantLoginUseCase);
    }

    @Test
    void shouldReturnUnauthorizedWhenCredentialsAreInvalid()
            throws Exception {

        when(
                tenantLoginUseCase.login(
                        EMAIL,
                        "senha-incorreta",
                        tenantId,
                        EXPECTED_CONTEXT
                )
        ).thenThrow(
                new InvalidCredentialsException()
        );

        performLogin(
                """
                        {
                            "email": "%s",
                            "password": "senha-incorreta",
                            "tenantId": "%s"
                        }
                        """.formatted(
                        EMAIL,
                        tenantId
                )
        )
                .andExpect(status().isUnauthorized())
                .andExpect(
                        jsonPath("$.title")
                                .value("Não autorizado")
                )
                .andExpect(
                        jsonPath("$.detail")
                                .value(
                                        "Credenciais inválidas ou sessão expirada."
                                )
                );

        verify(tenantLoginUseCase).login(
                EMAIL,
                "senha-incorreta",
                tenantId,
                EXPECTED_CONTEXT
        );
    }

    @Test
    void shouldRejectInvalidRefreshToken()
            throws Exception {

        String invalidToken =
                "invalid-refresh-token";

        when(
                rotateRefreshTokenUseCase.rotate(
                        invalidToken,
                        EXPECTED_CONTEXT
                )
        ).thenThrow(
                new InvalidRefreshSessionException()
        );

        mockMvc.perform(
                        post(AUTH + "/refresh")
                                .with(securityRequest())
                                .cookie(
                                        new Cookie(
                                                REFRESH_COOKIE,
                                                invalidToken
                                        )
                                )
                )
                .andExpect(status().isUnauthorized());

        verify(rotateRefreshTokenUseCase).rotate(
                invalidToken,
                EXPECTED_CONTEXT
        );

        verifyNoInteractions(
                tenantLoginUseCase,
                revokeRefreshSessionUseCase
        );
    }

    @Test
    void shouldAllowRepeatedLogout()
            throws Exception {

        String refreshToken =
                "example-refresh-token";

        for (int attempt = 0; attempt < 2; attempt++) {

            mockMvc.perform(
                            post(AUTH + "/logout")
                                    .with(securityRequest())
                                    .cookie(
                                            new Cookie(
                                                    REFRESH_COOKIE,
                                                    refreshToken
                                            )
                                    )
                    )
                    .andExpect(status().isNoContent())
                    .andExpect(
                            header().string(
                                    HttpHeaders.CACHE_CONTROL,
                                    "no-store"
                            )
                    )
                    .andExpect(
                            cookie().maxAge(
                                    REFRESH_COOKIE,
                                    0
                            )
                    )
                    .andExpect(
                            cookie().path(
                                    REFRESH_COOKIE,
                                    AUTH
                            )
                    );
        }

        verify(
                revokeRefreshSessionUseCase,
                times(2)
        ).revoke(
                refreshToken,
                EXPECTED_CONTEXT
        );

        verifyNoInteractions(
                tenantLoginUseCase,
                rotateRefreshTokenUseCase
        );
    }

    @Test
    void shouldRefreshWithCookieLimitedToEffectiveExpiration()
            throws Exception {

        String previousToken =
                "previous-refresh-token";

        String newRefreshToken =
                "new-refresh-token";

        String newAccessToken =
                "new-access-token";

        Instant effectiveExpiration =
                NOW.plus(Duration.ofHours(2));

        RotatedRefreshToken rotated =
                new RotatedRefreshToken(
                        newAccessToken,
                        newRefreshToken,
                        identity(),
                        effectiveExpiration
                );

        when(
                rotateRefreshTokenUseCase.rotate(
                        previousToken,
                        EXPECTED_CONTEXT
                )
        ).thenReturn(rotated);

        mockMvc.perform(
                        post(AUTH + "/refresh")
                                .with(securityRequest())
                                .cookie(
                                        new Cookie(
                                                REFRESH_COOKIE,
                                                previousToken
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.accessToken")
                                .value(newAccessToken)
                )
                .andExpect(
                        jsonPath("$.tokenType")
                                .value("Bearer")
                )
                .andExpect(
                        jsonPath("$.userId")
                                .value(userId.toString())
                )
                .andExpect(
                        jsonPath("$.tenantId")
                                .value(tenantId.toString())
                )
                .andExpect(
                        jsonPath("$.role")
                                .value("TENANT_OWNER")
                )
                .andExpect(
                        jsonPath("$.refreshToken").doesNotExist()
                )
                .andExpect(
                        jsonPath("$.refreshExpiresAt").doesNotExist()
                )
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                )
                .andExpect(
                        cookie().value(
                                REFRESH_COOKIE,
                                newRefreshToken
                        )
                )
                .andExpect(
                        cookie().maxAge(
                                REFRESH_COOKIE,
                                7200
                        )
                )
                .andExpect(
                        cookie().path(
                                REFRESH_COOKIE,
                                AUTH
                        )
                )
                .andExpect(
                        header().string(
                                HttpHeaders.SET_COOKIE,
                                allOf(
                                        containsString("HttpOnly"),
                                        containsString("Secure"),
                                        containsString("SameSite=Strict")
                                )
                        )
                );

        verify(rotateRefreshTokenUseCase).rotate(
                previousToken,
                EXPECTED_CONTEXT
        );

        verifyNoInteractions(
                tenantLoginUseCase,
                revokeRefreshSessionUseCase
        );
    }

    private AuthenticatedIdentity identity() {

        return new AuthenticatedIdentity(
                userId,
                tenantId,
                EMAIL,
                "Usuário Teste",
                TenantRole.TENANT_OWNER
        );
    }

    private IssuedLoginSession session() {

        return new IssuedLoginSession(
                "access-token-teste",
                "refresh-token-teste",
                identity(),
                NOW.plus(REFRESH_TTL)
        );
    }

    private String credentials() {

        return """
                {
                    "email": "%s",
                    "password": "%s"
                }
                """.formatted(
                EMAIL,
                PASSWORD
        );
    }

    private ResultActions performLogin(
            String body
    ) throws Exception {

        return mockMvc.perform(
                post(AUTH + "/login")
                        .with(securityRequest())
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(body)
        );
    }

    private ResultActions performSelection(
            String token,
            UUID selectedTenant
    ) throws Exception {

        return mockMvc.perform(
                post(AUTH + "/select-tenant")
                        .with(securityRequest())
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                """
                                        {
                                            "selectionToken": "%s",
                                            "tenantId": "%s"
                                        }
                                        """.formatted(
                                        token,
                                        selectedTenant
                                )
                        )
        );
    }

    private void assertAuthenticatedResponse(
            ResultActions result
    ) throws Exception {

        result
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.accessToken")
                                .value("access-token-teste")
                )
                .andExpect(
                        jsonPath("$.tokenType")
                                .value("Bearer")
                )
                .andExpect(
                        jsonPath("$.userId")
                                .value(userId.toString())
                )
                .andExpect(
                        jsonPath("$.tenantId")
                                .value(tenantId.toString())
                )
                .andExpect(
                        jsonPath("$.role")
                                .value("TENANT_OWNER")
                )
                .andExpect(
                        jsonPath("$.refreshToken").doesNotExist()
                )
                .andExpect(
                        jsonPath("$.refreshExpiresAt").doesNotExist()
                )
                .andExpect(
                        jsonPath("$.selectionToken").doesNotExist()
                )
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                )
                .andExpect(
                        cookie().value(
                                REFRESH_COOKIE,
                                "refresh-token-teste"
                        )
                )
                .andExpect(
                        cookie().maxAge(
                                REFRESH_COOKIE,
                                Math.toIntExact(
                                        REFRESH_TTL.toSeconds()
                                )
                        )
                )
                .andExpect(
                        cookie().path(
                                REFRESH_COOKIE,
                                AUTH
                        )
                )
                .andExpect(
                        header().string(
                                HttpHeaders.SET_COOKIE,
                                allOf(
                                        containsString("HttpOnly"),
                                        containsString("Secure"),
                                        containsString("SameSite=Strict")
                                )
                        )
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
