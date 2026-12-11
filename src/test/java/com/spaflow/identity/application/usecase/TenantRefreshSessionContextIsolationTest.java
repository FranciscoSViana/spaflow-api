package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.*;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantRefreshSessionContextIsolationTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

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
    private RefreshSessionRepositoryPort sessions;

    @Mock
    private RefreshSessionFamilyRepositoryPort families;

    @Mock
    private RefreshTokenGeneratorPort tokenGenerator;

    @Mock
    private UserRepositoryPort users;

    @Mock
    private TenantMembershipRepositoryPort memberships;

    @Mock
    private TenantRepositoryPort tenants;

    @Mock
    private TransactionTemplate transactions;

    @Mock
    private AccessTokenPort accessTokens;

    @Mock
    private SecurityAuditApplicationService audit;

    private RefreshSessionApplicationService service;

    @BeforeEach
    void setUp() {

        service = new RefreshSessionApplicationService(
                sessions,
                families,
                tokenGenerator,
                users,
                memberships,
                tenants,
                transactions,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new RefreshSessionPolicy(
                        Duration.ofDays(7),
                        Duration.ofDays(30)
                ),
                accessTokens,
                audit
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationContext.class,
            names = {"PLATFORM", "CUSTOMER"}
    )
    void shouldRejectGlobalRefreshToken(
            AuthenticationContext context
    ) {

        prepareFamily(context);

        simulateTransaction();

        assertThrows(
                InvalidRefreshSessionException.class,
                () -> service.rotate(
                        RAW_TOKEN,
                        CONTEXT
                )
        );

        verify(sessions, never())
                .findByTokenHashForUpdate(anyString());

        verify(sessions, never()).save(any());

        verify(families, never()).save(any());

        verify(sessions, never())
                .revokeActiveSessionsByFamilyId(
                        any(),
                        any()
                );

        verifyNoInteractions(
                users,
                memberships,
                tenants,
                accessTokens
        );

        verify(audit).recordInCurrentTransaction(
                null,
                null,
                SecurityAuditEventType.REFRESH_FAILURE,
                SecurityAuditOutcome.FAILURE,
                CONTEXT
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationContext.class,
            names = {"PLATFORM", "CUSTOMER"}
    )
    void shouldNotRevokeGlobalSession(
            AuthenticationContext context
    ) {

        prepareFamily(context);

        simulateLogoutTransaction();

        service.revoke(
                RAW_TOKEN,
                CONTEXT
        );

        verify(sessions, never())
                .findByTokenHashForUpdate(anyString());

        verify(families, never()).save(any());

        verify(sessions, never())
                .revokeActiveSessionsByFamilyId(
                        any(),
                        any()
                );

        verifyNoInteractions(
                audit,
                users,
                memberships,
                tenants,
                accessTokens
        );
    }

    private void prepareFamily(
            AuthenticationContext context
    ) {

        RefreshSessionFamily family =
                RefreshSessionFamily.create(
                        UUID.randomUUID(),
                        null,
                        context,
                        NOW.minusSeconds(3600)
                );

        when(tokenGenerator.hash(RAW_TOKEN))
                .thenReturn(TOKEN_HASH);

        when(sessions.findFamilyIdByTokenHash(
                TOKEN_HASH
        )).thenReturn(
                Optional.of(family.id())
        );

        when(families.findByIdForUpdate(
                family.id()
        )).thenReturn(
                Optional.of(family)
        );
    }

    private void simulateTransaction() {

        when(transactions.execute(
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

        }).when(transactions)
                .executeWithoutResult(any());
    }
}
