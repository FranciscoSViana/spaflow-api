package com.spaflow.customer.application.dto;

import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomerLinkRequestDetailsTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final UUID REQUEST_ID =
            UUID.randomUUID();

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    @Test
    void shouldExposePendingRequest() {

        var details = details(
                CustomerLinkRequestStatus.PENDING,
                NOW.plusSeconds(3600),
                null,
                null,
                null,
                null,
                false
        );

        assertEquals(
                CustomerLinkRequestState.PENDING,
                details.state(NOW)
        );
    }

    @Test
    void shouldExposeExpiredPendingRequest() {

        var details = details(
                CustomerLinkRequestStatus.PENDING,
                NOW,
                null,
                null,
                null,
                null,
                false
        );

        assertEquals(
                CustomerLinkRequestState.EXPIRED,
                details.state(NOW)
        );
    }

    @Test
    void shouldExposeApprovedRequest() {

        var details = approved(
                NOW.plusSeconds(900),
                null,
                null,
                null,
                false
        );

        var view =
                CustomerLinkRequestDetailsView.from(
                        details,
                        NOW
                );

        assertEquals(
                CustomerLinkRequestState.APPROVED,
                view.status()
        );

        assertTrue(view.canConfirm());

        assertFalse(view.linked());
    }

    @Test
    void shouldExposeConfirmedRequest() {

        var details = approved(
                NOW.plusSeconds(900),
                NOW.minusSeconds(10),
                NOW.minusSeconds(10),
                null,
                true
        );

        var view =
                CustomerLinkRequestDetailsView.from(
                        details,
                        NOW
                );

        assertEquals(
                CustomerLinkRequestState.CONFIRMED,
                view.status()
        );

        assertTrue(view.linked());

        assertFalse(view.canConfirm());
    }

    @Test
    void shouldExposeExpiredAuthorization() {

        var details = approved(
                NOW,
                null,
                null,
                null,
                false
        );

        assertEquals(
                CustomerLinkRequestState.AUTHORIZATION_EXPIRED,
                details.state(NOW)
        );
    }

    @Test
    void shouldExposeRevokedAuthorization() {

        var details = approved(
                NOW.plusSeconds(900),
                null,
                null,
                NOW.minusSeconds(1),
                false
        );

        assertEquals(
                CustomerLinkRequestState.AUTHORIZATION_REVOKED,
                details.state(NOW)
        );
    }

    @Test
    void shouldRejectMissingAuthorization() {

        var details = approved(
                null,
                null,
                null,
                null,
                false
        );

        assertEquals(
                CustomerLinkRequestState.AUTHORIZATION_UNAVAILABLE,
                details.state(NOW)
        );
    }

    @Test
    void shouldRejectConsumedAuthorizationWithoutConfirmation() {

        var details = approved(
                NOW.plusSeconds(900),
                null,
                NOW.minusSeconds(1),
                null,
                false
        );

        assertEquals(
                CustomerLinkRequestState.AUTHORIZATION_UNAVAILABLE,
                details.state(NOW)
        );
    }

    @Test
    void shouldNotExposeConfirmationWithoutExistingLink() {

        var details = approved(
                NOW.plusSeconds(900),
                NOW.minusSeconds(10),
                NOW.minusSeconds(10),
                null,
                false
        );

        var view =
                CustomerLinkRequestDetailsView.from(
                        details,
                        NOW
                );

        assertEquals(
                CustomerLinkRequestState.AUTHORIZATION_UNAVAILABLE,
                view.status()
        );

        assertFalse(view.canConfirm());

        assertFalse(view.linked());
    }

    @Test
    void shouldPreserveConfirmedStateAfterAuthorizationExpiration() {

        var details = approved(
                NOW.minusSeconds(1),
                NOW.minusSeconds(100),
                NOW.minusSeconds(100),
                null,
                true
        );

        assertEquals(
                CustomerLinkRequestState.CONFIRMED,
                details.state(NOW)
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CustomerLinkRequestStatus.class,
            names = {
                    "REJECTED",
                    "CANCELLED",
                    "EXPIRED"
            }
    )
    void shouldPreserveTerminalStates(
            CustomerLinkRequestStatus status
    ) {

        var details = details(
                status,
                NOW.minusSeconds(1),
                null,
                null,
                null,
                null,
                false
        );

        assertEquals(
                CustomerLinkRequestState.valueOf(
                        status.name()
                ),
                details.state(NOW)
        );
    }

    private CustomerLinkRequestDetails approved(
            Instant authorizationExpiresAt,
            Instant confirmedAt,
            Instant consumedAt,
            Instant revokedAt,
            boolean linked
    ) {

        return details(
                CustomerLinkRequestStatus.APPROVED,
                NOW.plusSeconds(3600),
                authorizationExpiresAt,
                confirmedAt,
                consumedAt,
                revokedAt,
                linked
        );
    }

    private CustomerLinkRequestDetails details(
            CustomerLinkRequestStatus status,
            Instant expiresAt,
            Instant authorizationExpiresAt,
            Instant confirmedAt,
            Instant consumedAt,
            Instant revokedAt,
            boolean linked
    ) {

        return new CustomerLinkRequestDetails(
                REQUEST_ID,
                TENANT_ID,
                status,
                NOW.minusSeconds(7200),
                expiresAt,
                status == CustomerLinkRequestStatus.APPROVED
                        ? NOW.minusSeconds(1800)
                        : null,
                confirmedAt,
                authorizationExpiresAt,
                consumedAt,
                revokedAt,
                linked
        );
    }
}
