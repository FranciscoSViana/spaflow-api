package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingIdempotencyPort;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.application.usecase.ResolvePublicCustomerIdentityUseCase;
import com.spaflow.service.application.usecase.PublicCatalogApplicationService;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
                verifications,
                customers,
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
                verifications,
                customers,
                createBooking
        );
    }

    @Test
    void shouldRejectUnknownToken() {

        mockTenant();

        when(crypto.hashToken(token))
                .thenReturn(tokenHash);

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

        verifyNoInteractions(
                identityResolver,
                customers,
                catalog,
                createBooking,
                idempotency
        );

        verify(verifications, never())
                .consumeToken(
                        any(),
                        anyString(),
                        any()
                );
    }
}
