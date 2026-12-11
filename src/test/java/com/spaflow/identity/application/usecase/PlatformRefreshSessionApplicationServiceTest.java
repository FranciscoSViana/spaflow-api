package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.application.port.out.ScopedAccessTokenPort;
import com.spaflow.identity.domain.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlatformRefreshSessionApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    private static final String OLD_TOKEN =
            "A".repeat(43);

    private static final String NEW_TOKEN =
            "B".repeat(43);

    private static final String OLD_HASH =
            "a".repeat(64);

    private static final String NEW_HASH =
            "b".repeat(64);

    private static final SecurityRequestContext CONTEXT =
            new SecurityRequestContext(
                    "192.0.2.10",
                    "SpaFlow-Test"
            );

    @Mock
    private RefreshSessionRepositoryPort sessionRepository;

    @Mock
    private RefreshSessionFamilyRepositoryPort familyRepository;

    @Mock
    private RefreshTokenGeneratorPort tokenGenerator;

    @Mock
    private PlatformSessionIdentityResolver identityResolver;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private ScopedAccessTokenPort accessTokenPort;

    @Mock
    private SecurityAuditApplicationService securityAudit;

    private PlatformRefreshSessionApplicationService service;

    private UUID userId;

    private RefreshSessionFamily family;

    private RefreshSession session;

    private ScopedAuthenticatedIdentity identity;

    @BeforeEach
    void setUp() {

        userId = UUID.randomUUID();

        family = RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.PLATFORM,
                NOW.minusSeconds(7200)
        );

        session = createSession(
                family,
                NOW.minusSeconds(3600),
                NOW.plusSeconds(3600)
        );

        identity = ScopedAuthenticatedIdentity.platform(
                userId,
                "admin@example.test",
                "Administrador Global",
                AuthenticationRole.PLATFORM_OWNER
        );

        service =
                new PlatformRefreshSessionApplicationService(
                        sessionRepository,
                        familyRepository,
                        tokenGenerator,
                        identityResolver,
                        transactionTemplate,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        new RefreshSessionPolicy(
                                Duration.ofDays(7),
                                Duration.ofDays(30)
                        ),
                        accessTokenPort,
                        securityAudit
                );
    }

    // =====================================================
    // ROTAÇÃO
    // =====================================================

    @Test
    void shouldRotatePlatformSession() {

        simulateTransaction();

        prepareLockedSession(family, session);

        when(identityResolver.resolve(family))
                .thenReturn(Optional.of(identity));

        when(tokenGenerator.generate())
                .thenReturn(NEW_TOKEN);

        when(tokenGenerator.hash(NEW_TOKEN))
                .thenReturn(NEW_HASH);

        when(accessTokenPort.issueScoped(identity))
                .thenReturn("new-access-token");

        var result = service.rotate(
                OLD_TOKEN,
                CONTEXT
        );

        assertEquals(
                "new-access-token",
                result.accessToken()
        );

        assertEquals(
                NEW_TOKEN,
                result.refreshToken()
        );

        assertEquals(identity, result.identity());

        var captor =
                ArgumentCaptor.forClass(
                        RefreshSession.class
                );

        verify(sessionRepository, times(2))
                .save(captor.capture());

        var replacement =
                captor.getAllValues().get(0);

        var revoked =
                captor.getAllValues().get(1);

        assertEquals(
                family.id(),
                replacement.familyId()
        );

        assertNull(replacement.tenantId());

        assertEquals(
                NEW_HASH,
                replacement.tokenHash()
        );

        assertEquals(
                session.id(),
                revoked.id()
        );

        assertEquals(
                replacement.id(),
                revoked.replacedBySessionId()
        );

        assertEquals(NOW, revoked.revokedAt());

        verify(securityAudit).recordInCurrentTransaction(
                userId,
                null,
                SecurityAuditEventType.REFRESH_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                CONTEXT
        );
    }

    @Test
    void shouldRejectMalformedToken() {

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        "invalid",
                        CONTEXT
                )
        );

        verifyNoInteractions(
                tokenGenerator,
                sessionRepository,
                familyRepository,
                transactionTemplate
        );

        verify(securityAudit).recordIndependentFailure(
                SecurityAuditEventType.REFRESH_FAILURE,
                CONTEXT
        );
    }

    @Test
    void shouldRejectUnknownToken() {

        simulateTransaction();

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(OLD_HASH);

        when(sessionRepository
                .findFamilyIdByTokenHash(OLD_HASH))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        OLD_TOKEN,
                        CONTEXT
                )
        );

        verifyNoInteractions(
                familyRepository,
                identityResolver,
                accessTokenPort
        );
    }

    @Test
    void shouldRejectExpiredSession() {

        simulateTransaction();

        var expired = createSession(
                family,
                NOW.minusSeconds(3600),
                NOW
        );

        prepareLockedSession(family, expired);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        OLD_TOKEN,
                        CONTEXT
                )
        );

        verifyNoInteractions(
                identityResolver,
                accessTokenPort
        );

        verify(sessionRepository, never()).save(any());

        verify(securityAudit).recordInCurrentTransaction(
                userId,
                null,
                SecurityAuditEventType.REFRESH_SESSION_EXPIRED,
                SecurityAuditOutcome.FAILURE,
                CONTEXT
        );
    }

    @Test
    void shouldRejectExpiredFamily() {

        simulateTransaction();

        var expiredFamily =
                RefreshSessionFamily.create(
                        userId,
                        null,
                        AuthenticationContext.PLATFORM,
                        NOW.minus(Duration.ofDays(30))
                );

        var expiredSession = createSession(
                expiredFamily,
                NOW.minusSeconds(3600),
                NOW.plusSeconds(3600)
        );

        prepareLockedSession(
                expiredFamily,
                expiredSession
        );

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        OLD_TOKEN,
                        CONTEXT
                )
        );

        verifyNoInteractions(
                identityResolver,
                accessTokenPort
        );

        verify(securityAudit).recordInCurrentTransaction(
                userId,
                null,
                SecurityAuditEventType.REFRESH_FAMILY_EXPIRED,
                SecurityAuditOutcome.FAILURE,
                CONTEXT
        );
    }

    @Test
    void shouldRejectRemovedPlatformMembership() {

        simulateTransaction();

        prepareLockedSession(family, session);

        when(identityResolver.resolve(family))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        OLD_TOKEN,
                        CONTEXT
                )
        );

        verify(tokenGenerator, never()).generate();

        verify(sessionRepository, never()).save(any());

        verifyNoInteractions(accessTokenPort);
    }

    @Test
    void shouldRejectIdentityFromDifferentUser() {

        simulateTransaction();

        prepareLockedSession(family, session);

        var otherIdentity =
                ScopedAuthenticatedIdentity.platform(
                        UUID.randomUUID(),
                        "other@example.test",
                        "Outro Administrador",
                        AuthenticationRole.PLATFORM_OWNER
                );

        when(identityResolver.resolve(family))
                .thenReturn(Optional.of(otherIdentity));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        OLD_TOKEN,
                        CONTEXT
                )
        );

        verify(sessionRepository, never()).save(any());

        verifyNoInteractions(accessTokenPort);
    }

    // =====================================================
    // ISOLAMENTO ENTRE CONTEXTOS
    // =====================================================

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationContext.class,
            names = {"TENANT", "CUSTOMER"}
    )
    void shouldRejectRefreshFromAnotherContext(
            AuthenticationContext context
    ) {

        simulateTransaction();

        var otherFamily = createFamily(context);

        prepareFamily(otherFamily);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        OLD_TOKEN,
                        CONTEXT
                )
        );

        verify(sessionRepository, never())
                .findByTokenHashForUpdate(anyString());

        verify(sessionRepository, never()).save(any());

        verify(familyRepository, never()).save(any());

        verifyNoInteractions(
                identityResolver,
                accessTokenPort
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationContext.class,
            names = {"TENANT", "CUSTOMER"}
    )
    void shouldNotRevokeFamilyFromAnotherContext(
            AuthenticationContext context
    ) {

        simulateLogoutTransaction();

        var otherFamily = createFamily(context);

        prepareFamily(otherFamily);

        service.revoke(
                OLD_TOKEN,
                CONTEXT
        );

        verify(sessionRepository, never())
                .findByTokenHashForUpdate(anyString());

        verify(familyRepository, never()).save(any());

        verify(sessionRepository, never())
                .revokeActiveSessionsByFamilyId(
                        any(),
                        any()
                );

        verifyNoInteractions(securityAudit);
    }

    // =====================================================
    // REUTILIZAÇÃO
    // =====================================================

    @Test
    void shouldRevokeFamilyWhenRotatedTokenIsReused() {

        simulateTransaction();

        var rotated = session.revoke(
                NOW.minusSeconds(60),
                UUID.randomUUID()
        );

        prepareLockedSession(family, rotated);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        OLD_TOKEN,
                        CONTEXT
                )
        );

        var captor =
                ArgumentCaptor.forClass(
                        RefreshSessionFamily.class
                );

        verify(familyRepository).save(
                captor.capture()
        );

        var revokedFamily = captor.getValue();

        assertFalse(revokedFamily.isActive());

        assertEquals(
                "REUSE_DETECTED",
                revokedFamily.revocationReason()
        );

        assertEquals(
                AuthenticationContext.PLATFORM,
                revokedFamily.authenticationContext()
        );

        verify(sessionRepository)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );

        verify(securityAudit).recordInCurrentTransaction(
                userId,
                null,
                SecurityAuditEventType.REFRESH_REUSE_DETECTED,
                SecurityAuditOutcome.FAILURE,
                CONTEXT
        );

        verifyNoInteractions(accessTokenPort);
    }

    // =====================================================
    // LOGOUT
    // =====================================================

    @Test
    void shouldRevokePlatformFamilyDuringLogout() {

        simulateLogoutTransaction();

        prepareLockedSession(family, session);

        service.revoke(
                OLD_TOKEN,
                CONTEXT
        );

        var captor =
                ArgumentCaptor.forClass(
                        RefreshSessionFamily.class
                );

        verify(familyRepository).save(
                captor.capture()
        );

        assertEquals(
                "LOGOUT",
                captor.getValue().revocationReason()
        );

        assertFalse(
                captor.getValue().isActive()
        );

        verify(sessionRepository)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );

        verify(securityAudit).recordInCurrentTransaction(
                userId,
                null,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                CONTEXT
        );
    }

    @Test
    void shouldAllowLogoutWithPreviouslyRotatedToken() {

        simulateLogoutTransaction();

        var rotated = session.revoke(
                NOW.minusSeconds(60),
                UUID.randomUUID()
        );

        prepareLockedSession(family, rotated);

        service.revoke(
                OLD_TOKEN,
                CONTEXT
        );

        verify(familyRepository).save(any());

        verify(sessionRepository)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );
    }

    @Test
    void shouldIgnoreLogoutWithoutToken() {

        service.revoke(
                null,
                CONTEXT
        );

        verifyNoInteractions(
                tokenGenerator,
                sessionRepository,
                familyRepository,
                transactionTemplate,
                securityAudit
        );
    }

    @Test
    void shouldIgnoreAlreadyRevokedFamily() {

        simulateLogoutTransaction();

        var revoked = family.revoke(
                NOW.minusSeconds(60),
                "LOGOUT"
        );

        prepareFamily(revoked);

        service.revoke(
                OLD_TOKEN,
                CONTEXT
        );

        verify(familyRepository, never()).save(any());

        verify(sessionRepository, never())
                .findByTokenHashForUpdate(anyString());

        verifyNoInteractions(securityAudit);
    }

    // =====================================================
    // FIXTURES
    // =====================================================

    private RefreshSessionFamily createFamily(
            AuthenticationContext context
    ) {

        return RefreshSessionFamily.create(
                userId,
                context == AuthenticationContext.TENANT
                        ? UUID.randomUUID()
                        : null,
                context,
                NOW.minusSeconds(7200)
        );
    }

    private RefreshSession createSession(
            RefreshSessionFamily requestedFamily,
            Instant createdAt,
            Instant expiresAt
    ) {

        return new RefreshSession(
                UUID.randomUUID(),
                requestedFamily.id(),
                requestedFamily.userId(),
                requestedFamily.tenantId(),
                OLD_HASH,
                createdAt,
                expiresAt,
                null,
                null
        );
    }

    private void prepareFamily(
            RefreshSessionFamily requestedFamily
    ) {

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(OLD_HASH);

        when(sessionRepository
                .findFamilyIdByTokenHash(OLD_HASH))
                .thenReturn(
                        Optional.of(requestedFamily.id())
                );

        when(familyRepository
                .findByIdForUpdate(requestedFamily.id()))
                .thenReturn(
                        Optional.of(requestedFamily)
                );
    }

    private void prepareLockedSession(
            RefreshSessionFamily requestedFamily,
            RefreshSession requestedSession
    ) {

        prepareFamily(requestedFamily);

        when(sessionRepository
                .findByTokenHashForUpdate(OLD_HASH))
                .thenReturn(
                        Optional.of(requestedSession)
                );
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

    private void simulateLogoutTransaction() {

        doAnswer(invocation -> {

            Consumer<TransactionStatus> callback =
                    invocation.getArgument(0);

            callback.accept(
                    mock(TransactionStatus.class)
            );

            return null;

        }).when(transactionTemplate)
                .executeWithoutResult(any());
    }
}
