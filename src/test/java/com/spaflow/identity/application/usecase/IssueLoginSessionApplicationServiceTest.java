package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.IssuedLoginSession;
import com.spaflow.identity.application.port.in.LoginCommand;
import com.spaflow.identity.application.port.in.LoginUseCase;
import com.spaflow.identity.application.port.out.AccessTokenPort;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.domain.model.RefreshSession;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import com.spaflow.identity.domain.model.RefreshSessionPolicy;
import com.spaflow.identity.domain.model.TenantRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IssueLoginSessionApplicationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-18T18:00:00Z");

    private static final String REFRESH_TOKEN = "A".repeat(43);

    private static final String TOKEN_HASH = "a".repeat(64);

    @Mock
    private LoginUseCase loginUseCase;

    @Mock
    private RefreshSessionFamilyRepositoryPort familyRepository;

    @Mock
    private RefreshSessionRepositoryPort sessionRepository;

    @Mock
    private RefreshTokenGeneratorPort tokenGenerator;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private AccessTokenPort accessTokenPort;

    private IssueLoginSessionApplicationService service;

    private SecurityAuditApplicationService securityAudit;

    @BeforeEach
    void setUp() {

        securityAudit = mock(SecurityAuditApplicationService.class);

        service = new IssueLoginSessionApplicationService(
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
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldCreateFamilyAndInitialRefreshSession() {

        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();

        LoginCommand command = new LoginCommand(
                "ana@spaflow.com.br",
                "SenhaSegura@2026",
                tenantId
        );

        AuthenticatedIdentity identity =
                new AuthenticatedIdentity(
                        userId,
                        tenantId,
                        "ana@spaflow.com.br",
                        "Ana Silva",
                        TenantRole.TENANT_ADMIN
                );

        when(transactionTemplate.execute(
                any(TransactionCallback.class)
        )).thenAnswer(invocation -> {

            TransactionCallback<IssuedLoginSession> callback =
                    invocation.getArgument(0);

            return callback.doInTransaction(
                    mock(TransactionStatus.class)
            );
        });

        when(loginUseCase.login(command))
                .thenReturn(identity);

        when(tokenGenerator.generate())
                .thenReturn(REFRESH_TOKEN);

        when(tokenGenerator.hash(REFRESH_TOKEN))
                .thenReturn(TOKEN_HASH);

        String accessToken = "jwt-assinado-para-teste";

        when(accessTokenPort.issue(identity))
                .thenReturn(accessToken);

        IssuedLoginSession result = service.issue(command);

        assertEquals(accessToken, result.accessToken());

        verify(accessTokenPort).issue(identity);

        assertEquals(REFRESH_TOKEN, result.refreshToken());
        assertEquals(identity, result.identity());

        ArgumentCaptor<RefreshSessionFamily> familyCaptor =
                ArgumentCaptor.forClass(
                        RefreshSessionFamily.class
                );

        ArgumentCaptor<RefreshSession> sessionCaptor =
                ArgumentCaptor.forClass(
                        RefreshSession.class
                );

        verify(familyRepository)
                .save(familyCaptor.capture());

        verify(sessionRepository)
                .save(sessionCaptor.capture());

        RefreshSessionFamily family =
                familyCaptor.getValue();

        RefreshSession session =
                sessionCaptor.getValue();

        assertAll(
                () -> assertEquals(
                        family.id(),
                        session.familyId()
                ),
                () -> assertEquals(
                        userId,
                        session.userId()
                ),
                () -> assertEquals(
                        tenantId,
                        session.tenantId()
                ),
                () -> assertEquals(
                        TOKEN_HASH,
                        session.tokenHash()
                ),
                () -> assertEquals(
                        NOW.plusSeconds(7 * 24 * 3600),
                        session.expiresAt()
                ),
                () -> assertTrue(session.isActive(NOW))
        );

        assertEquals(
                session.expiresAt(),
                result.refreshExpiresAt()
        );

        var order = inOrder(
                loginUseCase,
                familyRepository,
                sessionRepository
        );

        order.verify(loginUseCase).login(command);
        order.verify(familyRepository).save(any());
        order.verify(sessionRepository).save(any());

        verify(sessionRepository, never())
                .revokeActiveSessionsByFamilyId(
                        any(UUID.class),
                        any(Instant.class)
                );
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldFailWhenAccessTokenCannotBeIssued() {

        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();

        LoginCommand command = new LoginCommand(
                "ana@spaflow.com.br",
                "SenhaSegura@2026",
                tenantId
        );

        AuthenticatedIdentity identity =
                new AuthenticatedIdentity(
                        userId,
                        tenantId,
                        "ana@spaflow.com.br",
                        "Ana Silva",
                        TenantRole.TENANT_ADMIN
                );

        when(transactionTemplate.execute(
                any(TransactionCallback.class)
        )).thenAnswer(invocation -> {

            TransactionCallback<IssuedLoginSession> callback =
                    invocation.getArgument(0);

            return callback.doInTransaction(
                    mock(TransactionStatus.class)
            );
        });

        when(loginUseCase.login(command))
                .thenReturn(identity);

        when(tokenGenerator.generate())
                .thenReturn(REFRESH_TOKEN);

        when(tokenGenerator.hash(REFRESH_TOKEN))
                .thenReturn(TOKEN_HASH);

        when(accessTokenPort.issue(identity))
                .thenThrow(new IllegalStateException(
                        "Falha ao assinar JWT"
                ));

        assertThrows(
                IllegalStateException.class,
                () -> service.issue(command)
        );

        verify(familyRepository).save(any());
        verify(sessionRepository).save(any());
        verify(accessTokenPort).issue(identity);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldNotCreateSessionWhenAuthenticationFails() {

        UUID tenantId = UUID.randomUUID();

        LoginCommand command = new LoginCommand(
                "ana@spaflow.com.br",
                "SenhaIncorreta",
                tenantId
        );

        when(transactionTemplate.execute(
                any(TransactionCallback.class)
        )).thenAnswer(invocation -> {

            TransactionCallback<IssuedLoginSession> callback =
                    invocation.getArgument(0);

            return callback.doInTransaction(
                    mock(TransactionStatus.class)
            );
        });

        when(loginUseCase.login(command))
                .thenThrow(
                        new IllegalArgumentException(
                                "Falha na autenticação"
                        )
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.issue(command)
        );

        verifyNoInteractions(
                familyRepository,
                sessionRepository,
                tokenGenerator,
                accessTokenPort
        );
    }
}
