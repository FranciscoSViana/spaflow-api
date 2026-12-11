package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.application.port.out.ScopedAccessTokenPort;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.RefreshSession;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import com.spaflow.identity.domain.model.RefreshSessionPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomerRefreshSessionApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final String RAW_TOKEN =
            "A".repeat(43);

    private static final String REPLACEMENT_TOKEN =
            "B".repeat(43);

    private static final String TOKEN_HASH =
            "a".repeat(64);

    private static final String REPLACEMENT_HASH =
            "b".repeat(64);

    private static final Instant EXPIRES_AT =
            NOW.plusSeconds(3600);

    private RefreshSessionRepositoryPort sessions;

    private RefreshSessionFamilyRepositoryPort families;

    private RefreshTokenGeneratorPort generator;

    private CustomerSessionIdentityResolver resolver;

    private RefreshSessionPolicy policy;

    private ScopedAccessTokenPort accessTokens;

    private CustomerRefreshSessionApplicationService service;

    private RefreshSessionFamily family;

    private RefreshSession current;

    private ScopedAuthenticatedIdentity identity;

    private SecurityRequestContext context;

    @BeforeEach
    void setUp() {

        sessions =
                mock(RefreshSessionRepositoryPort.class);

        families =
                mock(RefreshSessionFamilyRepositoryPort.class);

        generator =
                mock(RefreshTokenGeneratorPort.class);

        resolver =
                mock(CustomerSessionIdentityResolver.class);

        policy =
                mock(RefreshSessionPolicy.class);

        accessTokens =
                mock(ScopedAccessTokenPort.class);

        TransactionTemplate transactionTemplate =
                mock(TransactionTemplate.class);

        TransactionStatus transactionStatus =
                mock(TransactionStatus.class);

        when(transactionTemplate.execute(any()))
                .thenAnswer(invocation -> {

                    TransactionCallback<?> callback =
                            invocation.getArgument(0);

                    return callback.doInTransaction(
                            transactionStatus
                    );
                });

        doAnswer(invocation -> {

            Consumer<TransactionStatus> callback =
                    invocation.getArgument(0);

            callback.accept(transactionStatus);

            return null;

        }).when(transactionTemplate)
                .executeWithoutResult(any());

        service =
                new CustomerRefreshSessionApplicationService(
                        sessions,
                        families,
                        generator,
                        resolver,
                        transactionTemplate,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        policy,
                        accessTokens
                );

        UUID userId = UUID.randomUUID();

        family = RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.CUSTOMER,
                NOW.minusSeconds(120)
        );

        current = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                userId,
                null,
                TOKEN_HASH,
                NOW.minusSeconds(60),
                EXPIRES_AT,
                null,
                null
        );

        identity = ScopedAuthenticatedIdentity.customer(
                userId,
                "customer@spaflow.test",
                "Cliente SpaFlow"
        );

        context = new SecurityRequestContext(
                "127.0.0.1",
                "SpaFlow Test"
        );
    }

    @Test
    void shouldRotateCustomerRefreshToken() {

        prepareValidSession();

        prepareSuccessfulRotation();

        var result = service.rotate(
                RAW_TOKEN,
                context
        );

        assertEquals(
                REPLACEMENT_TOKEN,
                result.refreshToken()
        );

        assertEquals(
                "access-token",
                result.accessToken()
        );

        assertEquals(
                identity,
                result.identity()
        );

        ArgumentCaptor<RefreshSession> captor =
                ArgumentCaptor.forClass(
                        RefreshSession.class
                );

        verify(sessions, times(2))
                .save(captor.capture());

        RefreshSession replacement =
                captor.getAllValues().get(0);

        RefreshSession revoked =
                captor.getAllValues().get(1);

        assertEquals(
                REPLACEMENT_HASH,
                replacement.tokenHash()
        );

        assertEquals(
                family.id(),
                replacement.familyId()
        );

        assertEquals(
                family.userId(),
                replacement.userId()
        );

        assertNull(replacement.tenantId());

        assertNull(replacement.revokedAt());

        assertEquals(
                current.id(),
                revoked.id()
        );

        assertEquals(
                NOW,
                revoked.revokedAt()
        );

        assertEquals(
                replacement.id(),
                revoked.replacedBySessionId()
        );

        verify(accessTokens)
                .issueScoped(identity);
    }

    @Test
    void shouldLockAccountBeforeFamilyAndSession() {

        prepareValidSession();

        prepareSuccessfulRotation();

        service.rotate(
                RAW_TOKEN,
                context
        );

        InOrder order = inOrder(
                generator,
                sessions,
                resolver,
                families,
                policy,
                accessTokens
        );

        order.verify(generator)
                .hash(RAW_TOKEN);

        order.verify(sessions)
                .findByTokenHash(TOKEN_HASH);

        order.verify(resolver)
                .lockAccount(family.userId());

        order.verify(families)
                .findByIdForUpdate(family.id());

        order.verify(sessions)
                .findByTokenHashForUpdate(TOKEN_HASH);

        order.verify(resolver)
                .resolve(family);

        order.verify(policy)
                .calculateExpiration(
                        family.createdAt(),
                        NOW
                );

        order.verify(generator)
                .generate();

        order.verify(generator)
                .hash(REPLACEMENT_TOKEN);

        order.verify(sessions)
                .save(
                        argThat(session ->
                                REPLACEMENT_HASH.equals(
                                        session.tokenHash()
                                )
                        )
                );

        order.verify(sessions)
                .save(
                        argThat(session ->
                                current.id().equals(
                                        session.id()
                                )
                                        && session.revokedAt() != null
                        )
                );

        order.verify(accessTokens)
                .issueScoped(identity);
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationContext.class,
            names = {"PLATFORM", "TENANT"}
    )
    void shouldRejectRefreshFromOtherContexts(
            AuthenticationContext authenticationContext
    ) {

        UUID tenantId =
                authenticationContext == AuthenticationContext.TENANT
                        ? UUID.randomUUID()
                        : null;

        RefreshSessionFamily otherFamily =
                RefreshSessionFamily.create(
                        family.userId(),
                        tenantId,
                        authenticationContext,
                        NOW.minusSeconds(120)
                );

        RefreshSession otherSession =
                new RefreshSession(
                        UUID.randomUUID(),
                        otherFamily.id(),
                        otherFamily.userId(),
                        tenantId,
                        TOKEN_HASH,
                        NOW.minusSeconds(60),
                        EXPIRES_AT,
                        null,
                        null
                );

        when(generator.hash(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        when(sessions.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(otherSession));

        if (authenticationContext
                == AuthenticationContext.PLATFORM) {

            when(resolver.lockAccount(otherFamily.userId()))
                    .thenReturn(true);

            when(families.findByIdForUpdate(otherFamily.id()))
                    .thenReturn(Optional.of(otherFamily));
        }

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(sessions)
                .findByTokenHash(TOKEN_HASH);

        if (authenticationContext
                == AuthenticationContext.TENANT) {

            verifyNoInteractions(
                    resolver,
                    families
            );

        } else {

            verify(resolver)
                    .lockAccount(otherFamily.userId());

            verify(families)
                    .findByIdForUpdate(otherFamily.id());

            verify(resolver, never())
                    .resolve(any());
        }

        verify(sessions, never())
                .findByTokenHashForUpdate(anyString());

        verify(sessions, never())
                .save(any());

        verify(families, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRejectUnknownRefreshToken() {

        when(generator.hash(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        when(sessions.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verifyNoInteractions(
                resolver,
                families,
                accessTokens
        );

        verify(sessions, never())
                .findByTokenHashForUpdate(anyString());

        verify(sessions, never())
                .save(any());
    }

    @Test
    void shouldRejectWhenCustomerAccountCannotBeLocked() {

        when(generator.hash(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        when(sessions.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(current));

        when(resolver.lockAccount(family.userId()))
                .thenReturn(false);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(resolver)
                .lockAccount(family.userId());

        verify(resolver, never())
                .resolve(any());

        verifyNoInteractions(
                families,
                accessTokens
        );

        verify(sessions, never())
                .findByTokenHashForUpdate(anyString());

        verify(sessions, never())
                .save(any());
    }

    @Test
    void shouldRejectWhenFamilyNoLongerExists() {

        prepareValidSession();

        when(families.findByIdForUpdate(family.id()))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(resolver)
                .lockAccount(family.userId());

        verify(families)
                .findByIdForUpdate(family.id());

        verify(sessions, never())
                .findByTokenHashForUpdate(anyString());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRejectFamilyRevokedWhileWaitingForAccountLock() {

        prepareValidSession();

        RefreshSessionFamily revoked =
                family.revoke(
                        NOW.minusSeconds(1),
                        "LOGOUT"
                );

        when(families.findByIdForUpdate(family.id()))
                .thenReturn(Optional.of(revoked));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(resolver)
                .lockAccount(family.userId());

        verify(families)
                .findByIdForUpdate(family.id());

        verify(sessions, never())
                .findByTokenHashForUpdate(anyString());

        verify(resolver, never())
                .resolve(any());

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRejectWhenSessionDisappearsAfterPreliminaryLookup() {

        prepareValidSession();

        when(sessions.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(sessions)
                .findByTokenHashForUpdate(TOKEN_HASH);

        verify(resolver, never())
                .resolve(any());

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRejectSessionWithDifferentIdentityAfterLock() {

        prepareValidSession();

        RefreshSession inconsistent =
                new RefreshSession(
                        current.id(),
                        family.id(),
                        UUID.randomUUID(),
                        null,
                        TOKEN_HASH,
                        current.createdAt(),
                        EXPIRES_AT,
                        null,
                        null
                );

        when(sessions.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(inconsistent));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(resolver, never())
                .resolve(any());

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRevokeFamilyOnTokenReuse() {

        prepareValidSession();

        RefreshSession reused =
                current.revoke(
                        NOW.minusSeconds(10),
                        UUID.randomUUID()
                );

        when(sessions.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(reused));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verifyFamilyRevocation();

        verify(resolver, never())
                .resolve(any());

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRejectRevokedTokenWithoutReplacement() {

        prepareValidSession();

        RefreshSession revoked =
                current.revoke(
                        NOW.minusSeconds(10),
                        null
                );

        when(sessions.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(revoked));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(families, never())
                .save(any());

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRejectExpiredSession() {

        prepareValidSession();

        RefreshSession expired = new RefreshSession(
                current.id(),
                family.id(),
                family.userId(),
                null,
                TOKEN_HASH,
                NOW.minusSeconds(60),
                NOW.minusSeconds(1),
                null,
                null
        );

        when(sessions.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(expired));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(sessions)
                .findByTokenHashForUpdate(TOKEN_HASH);

        verify(resolver, never())
                .resolve(any());

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRevokeWhenCustomerIsNoLongerEligible() {

        prepareValidSession();

        when(resolver.resolve(family))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verify(resolver)
                .resolve(family);

        verifyFamilyRevocation();

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRevokeWhenResolvedIdentityDoesNotMatchFamily() {

        prepareValidSession();

        ScopedAuthenticatedIdentity anotherIdentity =
                ScopedAuthenticatedIdentity.customer(
                        UUID.randomUUID(),
                        "another@spaflow.test",
                        "Outro Cliente"
                );

        when(resolver.resolve(family))
                .thenReturn(Optional.of(anotherIdentity));

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verifyFamilyRevocation();

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRevokeWhenMaximumSessionLifetimeIsReached() {

        prepareValidSession();

        when(resolver.resolve(family))
                .thenReturn(Optional.of(identity));

        when(policy.calculateExpiration(
                family.createdAt(),
                NOW
        )).thenReturn(NOW);

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        context
                )
        );

        verifyFamilyRevocation();

        verify(generator, never())
                .generate();

        verify(sessions, never())
                .save(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldRejectMalformedRefreshToken() {

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        "invalid",
                        context
                )
        );

        verifyNoInteractions(
                generator,
                sessions,
                families,
                resolver,
                policy,
                accessTokens
        );
    }

    @Test
    void shouldRevokeCustomerFamilyOnLogout() {

        prepareValidSession();

        service.revoke(
                RAW_TOKEN,
                context
        );

        verifyFamilyRevocation();

        verify(resolver, never())
                .resolve(any());

        verifyNoInteractions(accessTokens);
    }

    @Test
    void shouldLockAccountBeforeFamilyOnLogout() {

        prepareValidSession();

        service.revoke(
                RAW_TOKEN,
                context
        );

        InOrder order = inOrder(
                sessions,
                resolver,
                families
        );

        order.verify(sessions)
                .findByTokenHash(TOKEN_HASH);

        order.verify(resolver)
                .lockAccount(family.userId());

        order.verify(families)
                .findByIdForUpdate(family.id());

        order.verify(sessions)
                .findByTokenHashForUpdate(TOKEN_HASH);

        order.verify(families)
                .save(
                        argThat(candidate ->
                                family.id().equals(
                                        candidate.id()
                                )
                                        && !candidate.isActive()
                        )
                );

        order.verify(sessions)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );
    }

    @Test
    void shouldIgnoreLogoutForUnknownToken() {

        when(generator.hash(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        when(sessions.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.empty());

        assertDoesNotThrow(
                () -> service.revoke(
                        RAW_TOKEN,
                        context
                )
        );

        verifyNoInteractions(
                resolver,
                families,
                accessTokens
        );
    }

    @Test
    void shouldIgnoreLogoutWithoutCookie() {

        assertDoesNotThrow(
                () -> service.revoke(
                        null,
                        context
                )
        );

        verifyNoInteractions(
                generator,
                sessions,
                families,
                resolver,
                policy,
                accessTokens
        );
    }

    private void prepareValidSession() {

        when(generator.hash(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        // Consulta preliminar sem bloqueio.

        when(sessions.findByTokenHash(TOKEN_HASH))
                .thenReturn(Optional.of(current));

        // Bloqueio da conta antes da família.

        when(resolver.lockAccount(family.userId()))
                .thenReturn(true);

        // Bloqueio da família.

        when(families.findByIdForUpdate(family.id()))
                .thenReturn(Optional.of(family));

        // Releitura da sessão com bloqueio.

        when(sessions.findByTokenHashForUpdate(TOKEN_HASH))
                .thenReturn(Optional.of(current));
    }

    private void prepareSuccessfulRotation() {

        when(resolver.resolve(family))
                .thenReturn(Optional.of(identity));

        when(policy.calculateExpiration(
                family.createdAt(),
                NOW
        )).thenReturn(EXPIRES_AT);

        when(generator.generate())
                .thenReturn(REPLACEMENT_TOKEN);

        when(generator.hash(REPLACEMENT_TOKEN))
                .thenReturn(REPLACEMENT_HASH);

        when(accessTokens.issueScoped(identity))
                .thenReturn("access-token");
    }

    private void verifyFamilyRevocation() {

        verify(families)
                .save(
                        argThat(candidate ->
                                family.id().equals(
                                        candidate.id()
                                )
                                        && !candidate.isActive()
                        )
                );

        verify(sessions)
                .revokeActiveSessionsByFamilyId(
                        family.id(),
                        NOW
                );
    }
}
