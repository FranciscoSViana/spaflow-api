package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IssuePlatformLoginSessionApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    private static final String EMAIL =
            "admin@example.test";

    private static final String PASSWORD =
            "SenhaTeste@2026";

    private static final String RAW_TOKEN =
            "A".repeat(43);

    private static final String TOKEN_HASH =
            "a".repeat(64);

    private static final SecurityRequestContext CONTEXT =
            new SecurityRequestContext(
                    "192.0.2.10",
                    "SpaFlow-Test"
            );

    @Mock
    private PlatformLoginUseCase loginUseCase;

    @Mock
    private ScopedAccessTokenPort accessTokenPort;

    @Mock
    private RefreshSessionFamilyRepositoryPort familyRepository;

    @Mock
    private RefreshSessionRepositoryPort sessionRepository;

    @Mock
    private RefreshTokenGeneratorPort tokenGenerator;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private SecurityAuditApplicationService securityAudit;

    private IssuePlatformLoginSessionApplicationService service;

    private ScopedAuthenticatedIdentity identity;

    @BeforeEach
    void setUp() {

        service =
                new IssuePlatformLoginSessionApplicationService(
                        loginUseCase,
                        accessTokenPort,
                        familyRepository,
                        sessionRepository,
                        tokenGenerator,
                        transactionTemplate,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        new RefreshSessionPolicy(
                                Duration.ofDays(7),
                                Duration.ofDays(30)
                        ),
                        securityAudit
                );

        identity = ScopedAuthenticatedIdentity.platform(
                UUID.randomUUID(),
                EMAIL,
                "Administrador Global",
                AuthenticationRole.PLATFORM_OWNER
        );
    }

    @Test
    void shouldIssuePlatformSessionWithoutTenant() {

        simulateTransaction();

        prepareSuccessfulLogin();

        var result = service.issue(
                EMAIL,
                PASSWORD,
                CONTEXT
        );

        assertEquals("access-token", result.accessToken());

        assertEquals(RAW_TOKEN, result.refreshToken());

        assertEquals(identity, result.identity());

        assertEquals(
                NOW.plus(Duration.ofDays(7)),
                result.refreshExpiresAt()
        );

        var familyCaptor =
                ArgumentCaptor.forClass(
                        RefreshSessionFamily.class
                );

        verify(familyRepository).save(
                familyCaptor.capture()
        );

        var family = familyCaptor.getValue();

        assertNull(family.tenantId());

        assertEquals(
                AuthenticationContext.PLATFORM,
                family.authenticationContext()
        );

        assertEquals(
                identity.userId(),
                family.userId()
        );

        var sessionCaptor =
                ArgumentCaptor.forClass(
                        RefreshSession.class
                );

        verify(sessionRepository).save(
                sessionCaptor.capture()
        );

        var session = sessionCaptor.getValue();

        assertNull(session.tenantId());

        assertEquals(
                family.id(),
                session.familyId()
        );

        assertEquals(
                TOKEN_HASH,
                session.tokenHash()
        );

        assertTrue(session.isActive(NOW));

        verify(securityAudit).recordInCurrentTransaction(
                identity.userId(),
                null,
                SecurityAuditEventType.LOGIN_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                CONTEXT
        );
    }

    @Test
    void shouldRejectInvalidCredentials() {

        simulateTransaction();

        when(loginUseCase.login(EMAIL, PASSWORD))
                .thenThrow(new InvalidCredentialsException());

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.issue(
                        EMAIL,
                        PASSWORD,
                        CONTEXT
                )
        );

        verifyNoInteractions(
                familyRepository,
                sessionRepository,
                tokenGenerator,
                accessTokenPort
        );

        verify(securityAudit).recordIndependentFailure(
                SecurityAuditEventType.LOGIN_FAILURE,
                CONTEXT
        );
    }

    @Test
    void shouldRejectCustomerIdentity() {

        simulateTransaction();

        when(loginUseCase.login(EMAIL, PASSWORD))
                .thenReturn(
                        ScopedAuthenticatedIdentity.customer(
                                identity.userId(),
                                EMAIL,
                                "Cliente"
                        )
                );

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.issue(
                        EMAIL,
                        PASSWORD,
                        CONTEXT
                )
        );

        verifyNoInteractions(
                familyRepository,
                sessionRepository,
                tokenGenerator,
                accessTokenPort
        );

        verify(securityAudit).recordIndependentFailure(
                SecurityAuditEventType.LOGIN_FAILURE,
                CONTEXT
        );
    }

    @Test
    void shouldRejectTenantIdentity() {

        simulateTransaction();

        var tenantIdentity =
                new ScopedAuthenticatedIdentity(
                        identity.userId(),
                        UUID.randomUUID(),
                        EMAIL,
                        "Administrador",
                        AuthenticationContext.TENANT,
                        AuthenticationRole.TENANT_OWNER
                );

        when(loginUseCase.login(EMAIL, PASSWORD))
                .thenReturn(tenantIdentity);

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.issue(
                        EMAIL,
                        PASSWORD,
                        CONTEXT
                )
        );

        verifyNoInteractions(
                familyRepository,
                sessionRepository,
                tokenGenerator,
                accessTokenPort
        );
    }

    @Test
    void shouldRejectNullIdentity() {

        simulateTransaction();

        when(loginUseCase.login(EMAIL, PASSWORD))
                .thenReturn(null);

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.issue(
                        EMAIL,
                        PASSWORD,
                        CONTEXT
                )
        );

        verifyNoInteractions(
                familyRepository,
                sessionRepository,
                tokenGenerator,
                accessTokenPort
        );
    }

    @Test
    void shouldNotExposeTokensInToString() {

        var session = new IssuedScopedSession(
                "secret-access-token",
                "secret-refresh-token",
                identity,
                NOW.plusSeconds(3600)
        );

        assertFalse(
                session.toString()
                        .contains("secret-access-token")
        );

        assertFalse(
                session.toString()
                        .contains("secret-refresh-token")
        );
    }

    private void prepareSuccessfulLogin() {

        when(loginUseCase.login(EMAIL, PASSWORD))
                .thenReturn(identity);

        when(tokenGenerator.generate())
                .thenReturn(RAW_TOKEN);

        when(tokenGenerator.hash(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        when(accessTokenPort.issueScoped(identity))
                .thenReturn("access-token");
    }

    private void simulateTransaction() {

        when(transactionTemplate.execute(
                ArgumentMatchers
                        .<TransactionCallback<Object>>any()
        )).thenAnswer(invocation -> {

            TransactionCallback<?> callback =
                    invocation.getArgument(0);

            return callback.doInTransaction(
                    mock(TransactionStatus.class)
            );
        });
    }
}
