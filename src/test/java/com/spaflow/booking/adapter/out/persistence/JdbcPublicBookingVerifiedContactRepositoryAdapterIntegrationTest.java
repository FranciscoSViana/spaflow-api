package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.booking.application.usecase.MatchPublicBookingVerifiedContactUseCase;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcPublicBookingVerifiedContactRepositoryAdapterIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private PublicBookingVerifiedContactRepositoryPort repository;

    @Autowired
    private MatchPublicBookingVerifiedContactUseCase matchContact;

    private PublicBookingFixture booking;

    @BeforeEach
    void setUp() throws Exception {

        booking = createPublicBooking();
    }

    @Test
    void shouldRecoverOriginalVerifiedContact() {

        var contact = repository.find(
                booking.tenantId(),
                booking.bookingId()
        ).orElseThrow();

        assertThat(contact.tenantId())
                .isEqualTo(booking.tenantId());

        assertThat(contact.bookingId())
                .isEqualTo(booking.bookingId());

        assertThat(contact.originalVerificationId())
                .isEqualTo(booking.verificationId());

        assertThat(contact.channel())
                .isEqualTo(VerificationChannel.EMAIL);

        assertThat(contact.destination())
                .isEqualTo(
                        booking.verificationId()
                                + "@example.test"
                );
    }

    @Test
    void shouldNotRecoverContactFromAnotherTenant()
            throws Exception {

        PublicBookingFixture other =
                createPublicBooking();

        assertThat(repository.find(
                other.tenantId(),
                booking.bookingId()
        )).isEmpty();
    }

    @Test
    void shouldNotRecoverContactFromUnknownBooking() {

        assertThat(repository.find(
                booking.tenantId(),
                UUID.randomUUID()
        )).isEmpty();
    }

    @Test
    void shouldNotRecoverContactWithoutPublicOrigin() {

        jdbc.update("""
                        DELETE FROM public_booking_idempotency
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(repository.find(
                booking.tenantId(),
                booking.bookingId()
        )).isEmpty();
    }

    @Test
    void shouldNotRecoverContactFromUnconsumedVerification() {

        jdbc.update("""
                        UPDATE public_customer_verifications
                        SET consumed_at = NULL
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                booking.tenantId(),
                booking.verificationId()
        );

        assertThat(repository.find(
                booking.tenantId(),
                booking.bookingId()
        )).isEmpty();
    }

    @Test
    void shouldNotRecoverContactWithoutVerifiedTimestamp() {

        jdbc.update("""
                        UPDATE public_customer_verifications
                        SET email_verified_at = NULL
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                booking.tenantId(),
                booking.verificationId()
        );

        assertThat(repository.find(
                booking.tenantId(),
                booking.bookingId()
        )).isEmpty();
    }

    @Test
    void shouldMatchPersistedVerifiedEmail() {

        assertThat(matchContact.execute(
                booking.tenantId(),
                booking.bookingId(),
                booking.verificationId()
                        + "@example.test"
        )).isPresent();
    }

    @Test
    void shouldRejectPersistedUnverifiedPhone() {

        var contact = repository.find(
                booking.tenantId(),
                booking.bookingId()
        ).orElseThrow();

        assertThat(matchContact.execute(
                booking.tenantId(),
                booking.bookingId(),
                contact.phone()
        )).isEmpty();
    }

    @Test
    void shouldRecoverContactAfterOriginalTokenExpires() {

        jdbc.update("""
                        UPDATE public_customer_verifications
                        SET token_expires_at =
                            clock_timestamp() - INTERVAL '1 minute'
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                booking.tenantId(),
                booking.verificationId()
        );

        assertThat(repository.find(
                booking.tenantId(),
                booking.bookingId()
        )).isPresent();
    }
}
