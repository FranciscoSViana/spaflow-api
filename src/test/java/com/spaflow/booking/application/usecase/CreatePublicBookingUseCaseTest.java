package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingIdempotencyPort;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.application.usecase.ResolvePublicCustomerIdentityUseCase;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.service.application.usecase.PublicCatalogApplicationService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreatePublicBookingUseCaseTest {

    @Mock
    private FindPublicTenantUseCase tenantFinder;

    @Mock
    private CustomerVerificationRepositoryPort verifications;

    @Mock
    private OtpCryptoService crypto;

    @Mock
    private ResolvePublicCustomerIdentityUseCase identityResolver;

    @Mock
    private ManageCustomersUseCase customers;

    @Mock
    private PublicCatalogApplicationService catalog;

    @Mock
    private CreateIdempotentBookingUseCase createBooking;

    @Mock
    private PublicBookingIdempotencyPort idempotency;

    @Mock
    private ScheduleLockPort scheduleLock;

    @InjectMocks
    private CreatePublicBookingUseCase useCase;

    private final UUID tenantId = UUID.randomUUID();

    private final UUID key = UUID.randomUUID();

    private final String token = "A".repeat(43);

    private final String tokenHash = "a".repeat(64);

    private final String slug = "spa-test";

    private CreatePublicBookingUseCase.Command command(
            String verificationToken
    ) {

        return new CreatePublicBookingUseCase.Command(
                verificationToken,
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now().plusSeconds(86400),
                "Teste de agendamento"
        );
    }

    private void mockTenant() {

        when(tenantFinder.execute(slug))
                .thenReturn(
                        new FindPublicTenantUseCase.PublicTenant(
                                tenantId,
                                slug,
                                "Spa Test",
                                null,
                                "#65734B",
                                "#F5F0E6",
                                "America/Sao_Paulo"
                        )
                );
    }

    @Test
    void shouldRejectInvalidTokenFormat() {

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        key,
                        command("invalid")
                )
        ).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(
                tenantFinder,
                crypto,
                scheduleLock,
                verifications,
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );
    }

    @Test
    void shouldRejectMissingIdempotencyKey() {

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        null,
                        command(token)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(
                tenantFinder,
                crypto,
                scheduleLock,
                verifications,
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );
    }

    @Test
    void shouldRejectUnknownToken() {

        mockTenant();

        when(crypto.hashToken(token))
                .thenReturn(tokenHash);

        when(verifications.findByTokenHash(
                tenantId,
                tokenHash
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        key,
                        command(token)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        var order = inOrder(
                tenantFinder,
                crypto,
                verifications
        );

        order.verify(tenantFinder)
                .execute(slug);

        order.verify(crypto)
                .hashToken(token);

        order.verify(verifications)
                .findByTokenHash(
                        tenantId,
                        tokenHash
                );

        verifyNoInteractions(
                scheduleLock,
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );

        verifyNoMoreInteractions(verifications);
    }

    @Test
    void shouldNotCreateBookingWhenScheduleLockAcquisitionFails() {

        mockTenant();

        when(crypto.hashToken(token))
                .thenReturn(tokenHash);

        when(verifications.findByTokenHash(
                tenantId,
                tokenHash
        )).thenReturn(
                Optional.of(validVerification())
        );

        doThrow(new IllegalTransactionStateException(
                "Não foi possível adquirir o lock da agenda."
        )).when(scheduleLock).acquire(tenantId);

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        key,
                        command(token)
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );

        var order = inOrder(
                verifications,
                scheduleLock
        );

        order.verify(verifications)
                .findByTokenHash(tenantId, tokenHash);

        order.verify(scheduleLock)
                .acquire(tenantId);

        verifyNoMoreInteractions(verifications);

        verifyNoInteractions(
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );
    }

    @Test
    void shouldNotAcquireScheduleLockWhenTenantIsNotFound() {

        when(tenantFinder.execute(slug))
                .thenThrow(
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Estabelecimento não encontrado."
                        )
                );

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        key,
                        command(token)
                )
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> org.assertj.core.api.Assertions
                        .assertThat(exception.getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND)
        );

        verify(tenantFinder).execute(slug);

        verifyNoInteractions(
                crypto,
                scheduleLock,
                verifications,
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );
    }

    @Test
    void shouldRejectTokenRemovedAfterPreliminaryValidation() {

        mockTenant();

        when(crypto.hashToken(token))
                .thenReturn(tokenHash);

        when(verifications.findByTokenHash(
                tenantId,
                tokenHash
        )).thenReturn(
                Optional.of(validVerification())
        );

        when(verifications.findByTokenHashForUpdate(
                tenantId,
                tokenHash
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        key,
                        command(token)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        var order = inOrder(
                verifications,
                scheduleLock
        );

        order.verify(verifications)
                .findByTokenHash(tenantId, tokenHash);

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(verifications)
                .findByTokenHashForUpdate(
                        tenantId,
                        tokenHash
                );

        verifyNoMoreInteractions(verifications);

        verifyNoInteractions(
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );
    }

    @Test
    void shouldRejectExpiredTokenBeforeAcquiringScheduleLock() {

        mockTenant();

        when(crypto.hashToken(token))
                .thenReturn(tokenHash);

        when(verifications.findByTokenHash(
                tenantId,
                tokenHash
        )).thenReturn(
                Optional.of(expiredVerification())
        );

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        key,
                        command(token)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        verify(verifications)
                .findByTokenHash(tenantId, tokenHash);

        verifyNoMoreInteractions(verifications);

        verifyNoInteractions(
                scheduleLock,
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );
    }

    @Test
    void shouldRejectTokenExpiredAfterAcquiringScheduleLock() {

        mockTenant();

        var valid = validVerification();

        var expired =
                new CustomerVerificationRepositoryPort.Verification(
                        valid.id(),
                        valid.tenantId(),
                        valid.fullName(),
                        valid.email(),
                        valid.phone(),
                        valid.channel(),
                        valid.codeHash(),
                        valid.verifiedAt(),
                        valid.attempts(),
                        valid.resendCount(),
                        valid.expiresAt(),
                        valid.lastSentAt(),
                        valid.tokenHash(),
                        Instant.now().minusSeconds(1),
                        valid.consumedAt()
                );

        when(crypto.hashToken(token))
                .thenReturn(tokenHash);

        when(verifications.findByTokenHash(
                tenantId,
                tokenHash
        )).thenReturn(Optional.of(valid));

        when(verifications.findByTokenHashForUpdate(
                tenantId,
                tokenHash
        )).thenReturn(Optional.of(expired));

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        key,
                        command(token)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        var order = inOrder(
                verifications,
                scheduleLock
        );

        order.verify(verifications)
                .findByTokenHash(tenantId, tokenHash);

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(verifications)
                .findByTokenHashForUpdate(
                        tenantId,
                        tokenHash
                );

        verifyNoMoreInteractions(verifications);

        verifyNoInteractions(
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );
    }

    private CustomerVerificationRepositoryPort.Verification validVerification() {

        Instant now = Instant.now();

        return new CustomerVerificationRepositoryPort.Verification(
                UUID.randomUUID(),
                tenantId,
                "Cliente Teste",
                "cliente@example.test",
                "+5511999999999",
                VerificationChannel.EMAIL,
                "code-hash",
                now.minusSeconds(60),
                0,
                0,
                now.plusSeconds(300),
                now.minusSeconds(120),
                tokenHash,
                now.plusSeconds(600),
                null
        );
    }

    private CustomerVerificationRepositoryPort.Verification expiredVerification() {

        var valid = validVerification();

        return new CustomerVerificationRepositoryPort.Verification(
                valid.id(),
                valid.tenantId(),
                valid.fullName(),
                valid.email(),
                valid.phone(),
                valid.channel(),
                valid.codeHash(),
                valid.verifiedAt(),
                valid.attempts(),
                valid.resendCount(),
                valid.expiresAt(),
                valid.lastSentAt(),
                valid.tokenHash(),
                Instant.now().minusSeconds(1),
                valid.consumedAt()
        );
    }
}
