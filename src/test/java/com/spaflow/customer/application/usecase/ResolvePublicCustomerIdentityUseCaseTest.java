package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out.CustomerIdentityRepositoryPort;
import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort.Verification;
import com.spaflow.customer.domain.model.CustomerIdentityDecision;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ResolvePublicCustomerIdentityUseCaseTest {

    private CustomerIdentityRepositoryPort repository;

    private ResolvePublicCustomerIdentityUseCase useCase;

    private final UUID tenantId = UUID.randomUUID();

    private final UUID customerId = UUID.randomUUID();

    private static final String EMAIL =
            "cliente@example.com";

    private static final String PHONE =
            "+5511999990001";

    @BeforeEach
    void setUp() {

        repository = mock(
                CustomerIdentityRepositoryPort.class
        );

        useCase = new ResolvePublicCustomerIdentityUseCase(
                repository
        );
    }

    @Test
    void shouldResolveExistingCustomer() {

        when(repository.findByPhone(tenantId, PHONE))
                .thenReturn(Optional.of(customerId));

        when(repository.findByEmail(tenantId, EMAIL))
                .thenReturn(Set.of(customerId));

        var result = useCase.execute(
                tenantId,
                validVerification()
        );

        assertEquals(
                CustomerIdentityDecision.Type.EXISTING_CUSTOMER,
                result.type()
        );

        assertEquals(customerId, result.customerId());
    }

    @Test
    void shouldResolveNewCustomer() {

        when(repository.findByPhone(tenantId, PHONE))
                .thenReturn(Optional.empty());

        when(repository.findByEmail(tenantId, EMAIL))
                .thenReturn(Set.of());

        var result = useCase.execute(
                tenantId,
                validVerification()
        );

        assertEquals(
                CustomerIdentityDecision.Type.NEW_CUSTOMER,
                result.type()
        );
    }

    @Test
    void shouldRejectVerificationFromAnotherTenant() {

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        UUID.randomUUID(),
                        validVerification()
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectExpiredToken() {

        var verification = verification(
                Instant.now().minusSeconds(60),
                Instant.now().minusSeconds(1),
                null,
                "a".repeat(64)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        verification
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectConsumedToken() {

        var verification = verification(
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(600),
                Instant.now(),
                "a".repeat(64)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        verification
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectUnverifiedContact() {

        var verification = verification(
                null,
                Instant.now().plusSeconds(600),
                null,
                "a".repeat(64)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        verification
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectMissingTokenHash() {

        var verification = verification(
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(600),
                null,
                null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        verification
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldNormalizeEmailBeforeSearching() {

        when(repository.findByPhone(tenantId, PHONE))
                .thenReturn(Optional.empty());

        when(repository.findByEmail(tenantId, EMAIL))
                .thenReturn(Set.of());

        useCase.execute(
                tenantId,
                validVerification()
        );

        verify(repository).findByEmail(
                tenantId,
                EMAIL
        );
    }

    private Verification validVerification() {

        return verification(
                Instant.now().minusSeconds(60),
                Instant.now().plusSeconds(600),
                null,
                "a".repeat(64)
        );
    }

    private Verification verification(
            Instant verifiedAt,
            Instant tokenExpiresAt,
            Instant consumedAt,
            String tokenHash
    ) {

        Instant now = Instant.now();

        return new Verification(
                UUID.randomUUID(),
                tenantId,
                "Cliente Teste",
                " CLIENTE@EXAMPLE.COM ",
                PHONE,
                VerificationChannel.EMAIL,
                "b".repeat(64),
                verifiedAt,
                0,
                0,
                now.plusSeconds(300),
                now.minusSeconds(120),
                tokenHash,
                tokenExpiresAt,
                consumedAt
        );
    }
}
