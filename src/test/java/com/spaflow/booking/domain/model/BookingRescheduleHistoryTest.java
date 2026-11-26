package com.spaflow.booking.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BookingRescheduleHistoryTest {

    private static final UUID TENANT_ID = UUID.randomUUID();

    private static final UUID BOOKING_ID = UUID.randomUUID();

    private static final UUID USER_ID = UUID.randomUUID();

    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private static final Instant PREVIOUS_START = Instant.parse("2026-12-08T17:00:00Z");

    private static final Instant PREVIOUS_END = PREVIOUS_START.plusSeconds(3600);

    private static final Instant NEW_START = Instant.parse("2026-12-10T19:00:00Z");

    private static final Instant NEW_END = NEW_START.plusSeconds(3600);

    private static final Instant CHANGED_AT = Instant.parse("2026-11-26T15:00:00Z");

    @Test
    void shouldCreateAdministrativeHistory() {

        var history = history(
                BookingActorType.ADMIN_USER,
                USER_ID,
                null
        );

        assertEquals(
                BookingActorType.ADMIN_USER,
                history.actorType()
        );

        assertEquals(USER_ID, history.changedBy());

        assertNull(history.actorCustomerId());

        assertEquals(
                BookingActor.admin(USER_ID),
                history.actor()
        );
    }

    @Test
    void shouldCreatePublicCustomerHistory() {

        var history = history(
                BookingActorType.PUBLIC_CUSTOMER,
                null,
                CUSTOMER_ID
        );

        assertEquals(
                BookingActorType.PUBLIC_CUSTOMER,
                history.actorType()
        );

        assertNull(history.changedBy());

        assertEquals(
                CUSTOMER_ID,
                history.actorCustomerId()
        );

        assertEquals(
                BookingActor.customer(CUSTOMER_ID),
                history.actor()
        );
    }

    @Test
    void shouldCreateSystemHistory() {

        var history = history(
                BookingActorType.SYSTEM,
                null,
                null
        );

        assertEquals(
                BookingActor.system(),
                history.actor()
        );
    }

    @Test
    void shouldRejectAdministrativeActorWithCustomer() {

        assertThrows(
                IllegalArgumentException.class,
                () -> history(
                        BookingActorType.ADMIN_USER,
                        USER_ID,
                        CUSTOMER_ID
                )
        );
    }

    @Test
    void shouldRejectPublicActorWithUser() {

        assertThrows(
                IllegalArgumentException.class,
                () -> history(
                        BookingActorType.PUBLIC_CUSTOMER,
                        USER_ID,
                        CUSTOMER_ID
                )
        );
    }

    @Test
    void shouldRejectPublicActorWithoutCustomer() {

        assertThrows(
                NullPointerException.class,
                () -> history(
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectAdministrativeActorWithoutUser() {

        assertThrows(
                NullPointerException.class,
                () -> history(
                        BookingActorType.ADMIN_USER,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectSystemActorWithIdentity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> history(
                        BookingActorType.SYSTEM,
                        USER_ID,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullActorType() {

        assertThrows(
                NullPointerException.class,
                () -> history(
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldPreserveLegacyAdministrativeConstructor() {

        var history = legacyHistory(USER_ID);

        assertEquals(
                BookingActorType.ADMIN_USER,
                history.actorType()
        );

        assertEquals(USER_ID, history.changedBy());

        assertNull(history.actorCustomerId());
    }

    @Test
    void shouldPreserveLegacyUnspecifiedConstructor() {

        var history = legacyHistory(null);

        assertEquals(
                BookingActorType.LEGACY_UNSPECIFIED,
                history.actorType()
        );

        assertNull(history.changedBy());

        assertNull(history.actorCustomerId());
    }

    @Test
    void shouldRejectUnchangedStart() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingRescheduleHistory(
                        UUID.randomUUID(),
                        TENANT_ID,
                        BOOKING_ID,
                        PREVIOUS_START,
                        PREVIOUS_END,
                        PREVIOUS_START,
                        PREVIOUS_END,
                        USER_ID,
                        null,
                        CHANGED_AT,
                        BookingActorType.ADMIN_USER,
                        null
                )
        );
    }

    @Test
    void shouldRejectReasonLongerThan500Characters() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingRescheduleHistory(
                        UUID.randomUUID(),
                        TENANT_ID,
                        BOOKING_ID,
                        PREVIOUS_START,
                        PREVIOUS_END,
                        NEW_START,
                        NEW_END,
                        USER_ID,
                        "a".repeat(501),
                        CHANGED_AT,
                        BookingActorType.ADMIN_USER,
                        null
                )
        );
    }

    private BookingRescheduleHistory history(
            BookingActorType actorType,
            UUID userId,
            UUID customerId
    ) {

        return new BookingRescheduleHistory(
                UUID.randomUUID(),
                TENANT_ID,
                BOOKING_ID,
                PREVIOUS_START,
                PREVIOUS_END,
                NEW_START,
                NEW_END,
                userId,
                "Alteração de horário",
                CHANGED_AT,
                actorType,
                customerId
        );
    }

    private BookingRescheduleHistory legacyHistory(
            UUID changedBy
    ) {

        return new BookingRescheduleHistory(
                UUID.randomUUID(),
                TENANT_ID,
                BOOKING_ID,
                PREVIOUS_START,
                PREVIOUS_END,
                NEW_START,
                NEW_END,
                changedBy,
                "Alteração de horário",
                CHANGED_AT
        );
    }
}
