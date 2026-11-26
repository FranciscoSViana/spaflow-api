package com.spaflow.booking.domain.model;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BookingActorTest {

    @Test
    void shouldCreateAdministrativeActor() {

        UUID userId = UUID.randomUUID();

        BookingActor actor = BookingActor.admin(userId);

        assertEquals(BookingActorType.ADMIN_USER, actor.type());
        assertEquals(userId, actor.userId());
        assertNull(actor.customerId());
    }

    @Test
    void shouldCreatePublicCustomerActor() {

        UUID customerId = UUID.randomUUID();

        BookingActor actor = BookingActor.customer(customerId);

        assertEquals(BookingActorType.PUBLIC_CUSTOMER, actor.type());
        assertEquals(customerId, actor.customerId());
        assertNull(actor.userId());
    }

    @Test
    void shouldCreateSystemActor() {

        BookingActor actor = BookingActor.system();

        assertEquals(BookingActorType.SYSTEM, actor.type());
        assertNull(actor.userId());
        assertNull(actor.customerId());
    }

    @Test
    void shouldPreserveUnspecifiedLegacyActor() {

        BookingActor actor = BookingActor.legacy(null);

        assertEquals(
                BookingActorType.LEGACY_UNSPECIFIED,
                actor.type()
        );
    }

    @Test
    void shouldRejectAdministrativeActorWithCustomerId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingActor(
                        BookingActorType.ADMIN_USER,
                        UUID.randomUUID(),
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void shouldRejectPublicActorWithUserId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingActor(
                        BookingActorType.PUBLIC_CUSTOMER,
                        UUID.randomUUID(),
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void shouldRejectCustomerWithoutIdentity() {

        assertThrows(
                NullPointerException.class,
                () -> BookingActor.customer(null)
        );
    }

    @Test
    void shouldRejectSystemActorWithIdentity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingActor(
                        BookingActorType.SYSTEM,
                        UUID.randomUUID(),
                        null
                )
        );
    }
}
