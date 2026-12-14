package com.spaflow.access.domain.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SupportGrantPermissionTest {

    private static final String BOOKING_READ =
            "tenant.bookings.read";

    private static final String DESCRIPTION =
            "Consultar agendamentos";

    @Test
    void shouldCreateValidSupportPermission() {

        SupportGrantPermission permission =
                new SupportGrantPermission(
                        BOOKING_READ,
                        DESCRIPTION
                );

        assertAll(
                () -> assertEquals(
                        BOOKING_READ,
                        permission.code()
                ),
                () -> assertEquals(
                        DESCRIPTION,
                        permission.description()
                )
        );
    }

    @Test
    void shouldRejectNullCode() {

        assertThrows(
                NullPointerException.class,
                () -> new SupportGrantPermission(
                        null,
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldRejectNullDescription() {

        assertThrows(
                NullPointerException.class,
                () -> new SupportGrantPermission(
                        BOOKING_READ,
                        null
                )
        );
    }

    @Test
    void shouldRejectEmptyCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SupportGrantPermission(
                        "",
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldRejectBlankCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SupportGrantPermission(
                        "   ",
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldRejectPlatformPermission() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SupportGrantPermission(
                        "platform.support.grant",
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldRejectPermissionWithoutTenantPrefix() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SupportGrantPermission(
                        "bookings.read",
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldRejectPermissionWithUppercaseTenantPrefix() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SupportGrantPermission(
                        "TENANT.bookings.read",
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldRejectPermissionWithLeadingWhitespace() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SupportGrantPermission(
                        " " + BOOKING_READ,
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldAcceptCodeWithOneHundredFiftyCharacters() {

        String code =
                "tenant." + "a".repeat(143);

        assertEquals(150, code.length());

        SupportGrantPermission permission =
                assertDoesNotThrow(
                        () -> new SupportGrantPermission(
                                code,
                                DESCRIPTION
                        )
                );

        assertEquals(code, permission.code());
    }

    @Test
    void shouldRejectCodeLongerThanOneHundredFiftyCharacters() {

        String code =
                "tenant." + "a".repeat(144);

        assertEquals(151, code.length());

        assertThrows(
                IllegalArgumentException.class,
                () -> new SupportGrantPermission(
                        code,
                        DESCRIPTION
                )
        );
    }

    @Test
    void shouldImplementValueEquality() {

        SupportGrantPermission first =
                new SupportGrantPermission(
                        BOOKING_READ,
                        DESCRIPTION
                );

        SupportGrantPermission second =
                new SupportGrantPermission(
                        BOOKING_READ,
                        DESCRIPTION
                );

        assertAll(
                () -> assertEquals(first, second),
                () -> assertEquals(
                        first.hashCode(),
                        second.hashCode()
                )
        );
    }

    @Test
    void shouldDistinguishDifferentPermissionCodes() {

        SupportGrantPermission first =
                new SupportGrantPermission(
                        BOOKING_READ,
                        DESCRIPTION
                );

        SupportGrantPermission second =
                new SupportGrantPermission(
                        "tenant.services.read",
                        DESCRIPTION
                );

        assertNotEquals(first, second);
    }
}
