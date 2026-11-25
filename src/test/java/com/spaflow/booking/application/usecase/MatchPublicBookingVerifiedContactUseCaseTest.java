package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort.VerifiedContact;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MatchPublicBookingVerifiedContactUseCaseTest {

    @Mock
    private PublicBookingVerifiedContactRepositoryPort repository;

    private MatchPublicBookingVerifiedContactUseCase useCase;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID bookingId = UUID.randomUUID();

    private static final String EMAIL =
            "cliente@example.com";

    private static final String PHONE =
            "+5511999999999";

    @BeforeEach
    void setUp() {

        useCase =
                new MatchPublicBookingVerifiedContactUseCase(
                        repository
                );
    }

    private VerifiedContact contact(
            VerificationChannel channel
    ) {

        return new VerifiedContact(
                tenantId,
                bookingId,
                UUID.randomUUID(),
                "Cliente Teste",
                EMAIL,
                PHONE,
                channel
        );
    }

    @Test
    void shouldMatchOriginallyVerifiedEmail() {

        VerifiedContact contact =
                contact(VerificationChannel.EMAIL);

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(contact));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                EMAIL
        )).contains(contact);
    }

    @Test
    void shouldNormalizeSubmittedEmail() {

        VerifiedContact contact =
                contact(VerificationChannel.EMAIL);

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(contact));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                "  CLIENTE@EXAMPLE.COM  "
        )).contains(contact);
    }

    @Test
    void shouldRejectDifferentEmail() {

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(
                        contact(VerificationChannel.EMAIL)
                ));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                "outro@example.com"
        )).isEmpty();
    }

    @Test
    void shouldRejectUnverifiedSecondaryPhone() {

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(
                        contact(VerificationChannel.EMAIL)
                ));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                PHONE
        )).isEmpty();
    }

    @Test
    void shouldMatchOriginallyVerifiedPhone() {

        VerifiedContact contact =
                contact(VerificationChannel.SMS);

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(contact));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                PHONE
        )).contains(contact);
    }

    @Test
    void shouldRejectUnverifiedSecondaryEmail() {

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(
                        contact(VerificationChannel.SMS)
                ));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                EMAIL
        )).isEmpty();
    }

    @Test
    void shouldRejectDifferentPhone() {

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(
                        contact(VerificationChannel.SMS)
                ));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                "+5511888888888"
        )).isEmpty();
    }

    @Test
    void shouldRejectInvalidPhoneFormat() {

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.of(
                        contact(VerificationChannel.SMS)
                ));

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                "(11) 99999-9999"
        )).isEmpty();
    }

    @Test
    void shouldRejectUnknownBooking() {

        when(repository.find(tenantId, bookingId))
                .thenReturn(Optional.empty());

        assertThat(useCase.execute(
                tenantId,
                bookingId,
                EMAIL
        )).isEmpty();
    }

    @Test
    void shouldRejectInvalidInputWithoutQueryingRepository() {

        assertThat(useCase.execute(
                null, bookingId, EMAIL
        )).isEmpty();

        assertThat(useCase.execute(
                tenantId, null, EMAIL
        )).isEmpty();

        assertThat(useCase.execute(
                tenantId, bookingId, null
        )).isEmpty();

        assertThat(useCase.execute(
                tenantId, bookingId, " "
        )).isEmpty();

        assertThat(useCase.execute(
                tenantId, bookingId, "a".repeat(255)
        )).isEmpty();

        verifyNoInteractions(repository);
    }

    @Test
    void shouldReturnOnlyOriginallyVerifiedDestination() {

        assertThat(
                contact(VerificationChannel.EMAIL)
                        .destination()
        ).isEqualTo(EMAIL);

        assertThat(
                contact(VerificationChannel.SMS)
                        .destination()
        ).isEqualTo(PHONE);
    }

    @Test
    void shouldNotExposeContactInToString() {

        assertThat(
                contact(VerificationChannel.EMAIL)
                        .toString()
        )
                .doesNotContain(EMAIL)
                .doesNotContain(PHONE)
                .doesNotContain("Cliente Teste")
                .contains("[REDACTED]");
    }
}
