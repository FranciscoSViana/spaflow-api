package com.spaflow.booking.application.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BookingPolicyOverrideTest {

    @Test
    void shouldCreateDefaultWithoutOverride() {
        BookingPolicyOverride policy =
                BookingPolicyOverride.none();

        assertFalse(policy.shouldBypassAdvanceRules());
        assertNull(policy.reason());
    }

    @Test
    void shouldAllowAuthorizedOverrideWithReason() {
        BookingPolicyOverride policy =
                BookingPolicyOverride.authorized(
                        "Encaixe autorizado pela administração"
                );

        assertTrue(policy.shouldBypassAdvanceRules());
        assertEquals(
                "Encaixe autorizado pela administração",
                policy.reason()
        );
    }

    @Test
    void shouldRejectOverrideWithoutReason() {
        assertThrows(
                IllegalArgumentException.class,
                () -> BookingPolicyOverride.authorized(" ")
        );
    }

    @Test
    void shouldRejectReasonLongerThan500Characters() {
        assertThrows(
                IllegalArgumentException.class,
                () -> BookingPolicyOverride.authorized(
                        "A".repeat(501)
                )
        );
    }
}
