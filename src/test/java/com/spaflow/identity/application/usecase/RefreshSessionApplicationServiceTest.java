package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.RotatedRefreshToken;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.*;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import com.spaflow.tenant.domain.model.TenantStatus;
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
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RefreshSessionApplicationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-18T18:00:00Z");

    private static final String OLD_TOKEN = "A".repeat(43);
    private static final String NEW_TOKEN = "B".repeat(43);

    @Mock
    private RefreshSessionRepositoryPort sessionRepository;

    @Mock
    private RefreshSessionFamilyRepositoryPort familyRepository;

    @Mock
    private RefreshTokenGeneratorPort tokenGenerator;

    @Mock
    private UserRepositoryPort userRepository;

    @Mock
    private TenantMembershipRepositoryPort membershipRepository;

    @Mock
    private TenantRepositoryPort tenantRepository;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private AccessTokenPort accessTokenPort;

    @Mock
    private SecurityAuditApplicationService securityAudit;

    private RefreshSessionApplicationService service;

    private UUID tenantId;
    private User user;
    private RefreshSession session;
    private RefreshSessionFamily family;

    @BeforeEach
    void setUp() {

        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        service = new RefreshSessionApplicationService(
                sessionRepository,
                familyRepository,
                tokenGenerator,
                userRepository,
                membershipRepository,
                tenantRepository,
                transactionTemplate,
                clock,
                new RefreshSessionPolicy(
                        Duration.ofDays(7),
                        Duration.ofDays(30)
                ),
                accessTokenPort,
                securityAudit
        );

        tenantId = UUID.randomUUID();

        user = new User(
                UUID.randomUUID(),
                "ana@spaflow.com.br",
                "argon2-hash",
                "Ana Silva",
                UserStatus.ACTIVE,
                NOW.minusSeconds(3600),
                NOW.minusSeconds(7200),
                NOW.minusSeconds(3600)
        );

        family = RefreshSessionFamily.create(
                user.id(),
                tenantId,
                NOW.minusSeconds(7200)
        );

        session = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                user.id(),
                tenantId,
                "a".repeat(64),
                NOW.minusSeconds(3600),
                NOW.plusSeconds(3600),
                null,
                null
        );
    }

    private void simulateTransaction() {
        when(transactionTemplate.execute(
                ArgumentMatchers.<TransactionCallback<Object>>any()
        )).thenAnswer(invocation -> {

            TransactionCallback<?> callback =
                    invocation.getArgument(0);

            TransactionStatus status =
                    mock(TransactionStatus.class);

            return callback.doInTransaction(status);
        });
    }

    private void simulateLogoutTransaction() {

        doAnswer(invocation -> {

            Consumer<TransactionStatus> callback =
                    invocation.getArgument(0);

            callback.accept(mock(TransactionStatus.class));

            return null;

        }).when(transactionTemplate)
                .executeWithoutResult(any());
    }

    private void prepareSession(RefreshSession current) {

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(session.tokenHash());

        when(sessionRepository.findFamilyIdByTokenHash(
                session.tokenHash()
        )).thenReturn(Optional.of(family.id()));

        when(familyRepository.findByIdForUpdate(
                family.id()
        )).thenReturn(Optional.of(family));

        when(sessionRepository.findByTokenHashForUpdate(
                session.tokenHash()
        )).thenReturn(Optional.of(current));
    }

    @Test
    void shouldRejectMalformedToken() {

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate("invalid")
        );

        verifyNoInteractions(
                sessionRepository,
                familyRepository,
                transactionTemplate
        );

        verify(securityAudit)
                .recordIndependentFailure(
                        eq(SecurityAuditEventType.REFRESH_FAILURE),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldRejectUnknownToken() {

        simulateTransaction();

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(session.tokenHash());

        when(sessionRepository.findFamilyIdByTokenHash(
                session.tokenHash()
        )).thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(OLD_TOKEN)
        );

        verifyNoInteractions(familyRepository);

        verify(sessionRepository, never()).save(any());

        verify(securityAudit)
                .recordInCurrentTransaction(
                        isNull(),
                        isNull(),
                        eq(SecurityAuditEventType.REFRESH_FAILURE),
                        eq(SecurityAuditOutcome.FAILURE),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldRejectRevokedSessionWithoutReplacement() {

        simulateTransaction();

        RefreshSession revoked = session.revoke(NOW, null);

        prepareSession(revoked);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(OLD_TOKEN)
        );

        verify(familyRepository, never()).save(any());

        verify(sessionRepository, never())
                .revokeActiveSessionsByFamilyId(
                        any(UUID.class),
                        any(Instant.class)
                );

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.REFRESH_FAILURE),
                        eq(SecurityAuditOutcome.FAILURE),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldRotateValidSession() {

        simulateTransaction();
        prepareSession(session);

        when(userRepository.findById(user.id()))
                .thenReturn(Optional.of(user));

        Tenant tenant = mock(Tenant.class);

        when(tenant.getStatus())
                .thenReturn(TenantStatus.ACTIVE);

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        TenantMembership membership =
                TenantMembership.create(
                        tenantId,
                        user.id(),
                        TenantRole.TENANT_ADMIN
                );

        when(membershipRepository.findByTenantIdAndUserId(
                tenantId,
                user.id()
        )).thenReturn(Optional.of(membership));

        when(tokenGenerator.generate())
                .thenReturn(NEW_TOKEN);

        when(tokenGenerator.hash(NEW_TOKEN))
                .thenReturn("b".repeat(64));

        when(accessTokenPort.issue(
                any(AuthenticatedIdentity.class)
        )).thenReturn("access-token-renovado");

        RotatedRefreshToken result =
                service.rotate(OLD_TOKEN);

        assertEquals(NEW_TOKEN, result.refreshToken());
        assertEquals(user.id(), result.identity().userId());
        assertEquals(tenantId, result.identity().tenantId());

        assertEquals(
                TenantRole.TENANT_ADMIN,
                result.identity().role()
        );

        ArgumentCaptor<RefreshSession> captor =
                ArgumentCaptor.forClass(RefreshSession.class);

        verify(sessionRepository, times(2))
                .save(captor.capture());

        RefreshSession replacement =
                captor.getAllValues().get(0);

        RefreshSession revoked =
                captor.getAllValues().get(1);

        assertEquals(
                session.familyId(),
                replacement.familyId()
        );

        assertEquals(
                session.familyId(),
                revoked.familyId()
        );

        assertEquals(
                replacement.id(),
                revoked.replacedBySessionId()
        );

        assertNotNull(revoked.revokedAt());

        assertEquals(
                "access-token-renovado",
                result.accessToken()
        );

        assertEquals(
                NOW.plus(Duration.ofDays(7)),
                result.refreshExpiresAt()
        );

        verify(accessTokenPort).issue(result.identity());

        verify(familyRepository, never()).save(any());

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.REFRESH_SUCCESS),
                        eq(SecurityAuditOutcome.SUCCESS),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldRevokeFamilyWhenRotatedTokenIsReused() {

        simulateTransaction();

        RefreshSession previouslyRotated =
                session.revoke(NOW.minusSeconds(60), UUID.randomUUID());

        prepareSession(previouslyRotated);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(OLD_TOKEN)
        );

        ArgumentCaptor<RefreshSessionFamily> captor =
                ArgumentCaptor.forClass(RefreshSessionFamily.class);

        verify(familyRepository).save(captor.capture());

        RefreshSessionFamily revokedFamily =
                captor.getValue();

        assertEquals(family.id(), revokedFamily.id());
        assertEquals(NOW, revokedFamily.revokedAt());

        assertEquals(
                "REUSE_DETECTED",
                revokedFamily.revocationReason()
        );

        verify(sessionRepository)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );

        verify(tokenGenerator, never()).generate();

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.SESSION_FAMILY_REVOKED),
                        eq(SecurityAuditOutcome.SUCCESS),
                        any(SecurityRequestContext.class)
                );

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.REFRESH_REUSE_DETECTED),
                        eq(SecurityAuditOutcome.FAILURE),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldRejectNullRefreshToken() {

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(null)
        );

        verifyNoInteractions(
                tokenGenerator,
                sessionRepository,
                familyRepository,
                transactionTemplate
        );

        verify(securityAudit)
                .recordIndependentFailure(
                        eq(SecurityAuditEventType.REFRESH_FAILURE),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldRejectExpiredRefreshSession() {

        simulateTransaction();

        RefreshSession expiredSession = new RefreshSession(
                session.id(),
                family.id(),
                user.id(),
                tenantId,
                session.tokenHash(),
                NOW.minusSeconds(7200),
                NOW.minusSeconds(3600),
                null,
                null
        );

        prepareSession(expiredSession);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(OLD_TOKEN)
        );

        verify(tokenGenerator, never()).generate();

        verify(sessionRepository, never()).save(any());

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.REFRESH_SESSION_EXPIRED),
                        eq(SecurityAuditOutcome.FAILURE),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldIgnoreLogoutWithoutRefreshToken() {

        assertDoesNotThrow(
                () -> service.revoke(null)
        );

        verifyNoInteractions(
                tokenGenerator,
                sessionRepository,
                familyRepository,
                transactionTemplate
        );

        verifyNoInteractions(securityAudit);
    }

    @Test
    void shouldIgnoreLogoutWithMalformedToken() {

        assertDoesNotThrow(
                () -> service.revoke("token-invalido")
        );

        verifyNoInteractions(
                tokenGenerator,
                sessionRepository,
                familyRepository,
                transactionTemplate
        );

        verifyNoInteractions(securityAudit);
    }

    @Test
    void shouldRevokeEntireFamilyOnLogout() {

        simulateLogoutTransaction();
        prepareSession(session);

        service.revoke(OLD_TOKEN);

        ArgumentCaptor<RefreshSessionFamily> captor =
                ArgumentCaptor.forClass(
                        RefreshSessionFamily.class
                );

        var order = inOrder(
                sessionRepository,
                familyRepository
        );

        order.verify(sessionRepository)
                .findFamilyIdByTokenHash(
                        session.tokenHash()
                );

        order.verify(familyRepository)
                .findByIdForUpdate(family.id());

        order.verify(sessionRepository)
                .findByTokenHashForUpdate(
                        session.tokenHash()
                );

        order.verify(familyRepository)
                .save(captor.capture());

        order.verify(sessionRepository)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );

        RefreshSessionFamily revokedFamily =
                captor.getValue();

        assertAll(
                () -> assertEquals(
                        family.id(),
                        revokedFamily.id()
                ),
                () -> assertEquals(
                        family.userId(),
                        revokedFamily.userId()
                ),
                () -> assertEquals(
                        family.tenantId(),
                        revokedFamily.tenantId()
                ),
                () -> assertEquals(
                        family.createdAt(),
                        revokedFamily.createdAt()
                ),
                () -> assertEquals(
                        NOW,
                        revokedFamily.revokedAt()
                ),
                () -> assertEquals(
                        "LOGOUT",
                        revokedFamily.revocationReason()
                ),
                () -> assertFalse(
                        revokedFamily.isActive()
                )
        );

        verify(sessionRepository, never()).save(any());

        verify(tokenGenerator, never()).generate();

        verifyNoInteractions(
                userRepository,
                membershipRepository,
                tenantRepository
        );

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.SESSION_FAMILY_REVOKED),
                        eq(SecurityAuditOutcome.SUCCESS),
                        any(SecurityRequestContext.class)
                );

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.LOGOUT_SUCCESS),
                        eq(SecurityAuditOutcome.SUCCESS),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldRevokeFamilyOnLogoutWithRotatedToken() {

        simulateLogoutTransaction();

        RefreshSession rotatedSession =
                session.revoke(
                        NOW.minusSeconds(60),
                        UUID.randomUUID()
                );

        prepareSession(rotatedSession);

        service.revoke(OLD_TOKEN);

        ArgumentCaptor<RefreshSessionFamily> captor =
                ArgumentCaptor.forClass(
                        RefreshSessionFamily.class
                );

        verify(familyRepository)
                .save(captor.capture());

        RefreshSessionFamily revokedFamily =
                captor.getValue();

        assertEquals(family.id(), revokedFamily.id());
        assertEquals(NOW, revokedFamily.revokedAt());
        assertEquals("LOGOUT", revokedFamily.revocationReason());
        assertFalse(revokedFamily.isActive());

        verify(sessionRepository)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );

        verify(sessionRepository, never()).save(any());

        verify(tokenGenerator, never()).generate();

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.SESSION_FAMILY_REVOKED),
                        eq(SecurityAuditOutcome.SUCCESS),
                        any(SecurityRequestContext.class)
                );

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.LOGOUT_SUCCESS),
                        eq(SecurityAuditOutcome.SUCCESS),
                        any(SecurityRequestContext.class)
                );
    }

    @Test
    void shouldPreserveAlreadyRevokedFamilyOnLogout() {

        simulateLogoutTransaction();

        RefreshSessionFamily revokedFamily =
                family.revoke(
                        NOW.minusSeconds(60),
                        "REUSE_DETECTED"
                );

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(session.tokenHash());

        when(sessionRepository.findFamilyIdByTokenHash(
                session.tokenHash()
        )).thenReturn(Optional.of(family.id()));

        when(familyRepository.findByIdForUpdate(
                family.id()
        )).thenReturn(Optional.of(revokedFamily));

        assertDoesNotThrow(
                () -> service.revoke(OLD_TOKEN)
        );

        verify(familyRepository, never()).save(any());

        verify(sessionRepository, never())
                .findByTokenHashForUpdate(any());

        verify(sessionRepository, never())
                .revokeActiveSessionsByFamilyId(
                        any(UUID.class),
                        any(Instant.class)
                );

        verify(sessionRepository, never()).save(any());

        verify(tokenGenerator, never()).generate();

        verifyNoInteractions(securityAudit);
    }

    @Test
    void shouldIgnoreLogoutWithExpiredUnrotatedToken() {

        simulateLogoutTransaction();

        RefreshSession expiredSession =
                new RefreshSession(
                        session.id(),
                        family.id(),
                        user.id(),
                        tenantId,
                        session.tokenHash(),
                        NOW.minusSeconds(7200),
                        NOW.minusSeconds(3600),
                        null,
                        null
                );

        prepareSession(expiredSession);

        assertDoesNotThrow(
                () -> service.revoke(OLD_TOKEN)
        );

        verify(familyRepository, never()).save(any());

        verify(sessionRepository, never())
                .revokeActiveSessionsByFamilyId(
                        any(UUID.class),
                        any(Instant.class)
                );

        verify(sessionRepository, never()).save(any());

        verify(tokenGenerator, never()).generate();

        verifyNoInteractions(securityAudit);
    }

    @Test
    void shouldIgnoreLogoutWithUnknownToken() {

        simulateLogoutTransaction();

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(session.tokenHash());

        when(sessionRepository.findFamilyIdByTokenHash(
                session.tokenHash()
        )).thenReturn(Optional.empty());

        assertDoesNotThrow(
                () -> service.revoke(OLD_TOKEN)
        );

        verifyNoInteractions(familyRepository);

        verify(sessionRepository, never())
                .findByTokenHashForUpdate(any());

        verify(sessionRepository, never())
                .revokeActiveSessionsByFamilyId(
                        any(UUID.class),
                        any(Instant.class)
                );

        verify(sessionRepository, never()).save(any());

        verify(tokenGenerator, never()).generate();

        verifyNoInteractions(securityAudit);
    }

    @Test
    void shouldNotRevokeFamilyWhenSessionTenantDoesNotMatch() {

        simulateLogoutTransaction();

        RefreshSession inconsistentSession =
                new RefreshSession(
                        session.id(),
                        family.id(),
                        user.id(),
                        UUID.randomUUID(),
                        session.tokenHash(),
                        session.createdAt(),
                        session.expiresAt(),
                        null,
                        null
                );

        prepareSession(inconsistentSession);

        assertDoesNotThrow(
                () -> service.revoke(OLD_TOKEN)
        );

        verify(familyRepository, never()).save(any());

        verify(sessionRepository, never())
                .revokeActiveSessionsByFamilyId(
                        any(UUID.class),
                        any(Instant.class)
                );

        verify(sessionRepository, never()).save(any());

        verify(tokenGenerator, never()).generate();

        verifyNoInteractions(securityAudit);
    }

    @Test
    void shouldRejectExpiredRefreshSessionFamily() {

        simulateTransaction();

        RefreshSessionFamily expiredFamily =
                RefreshSessionFamily.create(
                        user.id(),
                        tenantId,
                        NOW.minus(Duration.ofDays(31))
                );

        RefreshSession expiredSession =
                new RefreshSession(
                        UUID.randomUUID(),
                        expiredFamily.id(),
                        user.id(),
                        tenantId,
                        session.tokenHash(),
                        NOW.minus(Duration.ofDays(2)),
                        NOW.minus(Duration.ofDays(1)),
                        null,
                        null
                );

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(expiredSession.tokenHash());

        when(sessionRepository.findFamilyIdByTokenHash(
                expiredSession.tokenHash()
        )).thenReturn(Optional.of(expiredFamily.id()));

        when(familyRepository.findByIdForUpdate(
                expiredFamily.id()
        )).thenReturn(Optional.of(expiredFamily));

        when(sessionRepository.findByTokenHashForUpdate(
                expiredSession.tokenHash()
        )).thenReturn(Optional.of(expiredSession));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(OLD_TOKEN)
        );

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.REFRESH_FAMILY_EXPIRED),
                        eq(SecurityAuditOutcome.FAILURE),
                        any(SecurityRequestContext.class)
                );

        verify(sessionRepository, never()).save(any());

        verify(familyRepository, never()).save(any());

        verifyNoInteractions(
                userRepository,
                membershipRepository,
                tenantRepository,
                accessTokenPort
        );

        verifyNoMoreInteractions(securityAudit);
    }

    @Test
    void shouldRejectRefreshAtExactFamilyExpirationBoundary() {

        simulateTransaction();

        RefreshSessionFamily expiredFamily =
                RefreshSessionFamily.create(
                        user.id(),
                        tenantId,
                        NOW.minus(Duration.ofDays(30))
                );

        RefreshSession expiredSession =
                new RefreshSession(
                        UUID.randomUUID(),
                        expiredFamily.id(),
                        user.id(),
                        tenantId,
                        session.tokenHash(),
                        NOW.minus(Duration.ofDays(7)),
                        NOW,
                        null,
                        null
                );

        when(tokenGenerator.hash(OLD_TOKEN))
                .thenReturn(expiredSession.tokenHash());

        when(sessionRepository.findFamilyIdByTokenHash(
                expiredSession.tokenHash()
        )).thenReturn(Optional.of(expiredFamily.id()));

        when(familyRepository.findByIdForUpdate(
                expiredFamily.id()
        )).thenReturn(Optional.of(expiredFamily));

        when(sessionRepository.findByTokenHashForUpdate(
                expiredSession.tokenHash()
        )).thenReturn(Optional.of(expiredSession));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(OLD_TOKEN)
        );

        verify(securityAudit)
                .recordInCurrentTransaction(
                        eq(user.id()),
                        eq(tenantId),
                        eq(SecurityAuditEventType.REFRESH_FAMILY_EXPIRED),
                        eq(SecurityAuditOutcome.FAILURE),
                        any(SecurityRequestContext.class)
                );

        verify(sessionRepository, never()).save(any());

        verify(familyRepository, never()).save(any());

        verifyNoInteractions(
                userRepository,
                membershipRepository,
                tenantRepository,
                accessTokenPort
        );

        verifyNoMoreInteractions(securityAudit);
    }
}
