package com.spaflow.shared.domain.policy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class TenantTimezonePolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "UTC",
            "America/Sao_Paulo",
            "America/Manaus",
            "America/Recife",
            "America/Fortaleza",
            "America/Rio_Branco",
            "America/New_York",
            "America/Los_Angeles",
            "America/Argentina/Buenos_Aires",
            "Europe/Lisbon",
            "Europe/London",
            "Europe/Paris",
            "Europe/Berlin",
            "Asia/Tokyo",
            "Asia/Kolkata",
            "Asia/Kathmandu",
            "Australia/Sydney",
            "Australia/Lord_Howe",
            "Pacific/Auckland",
            "Pacific/Apia",
            "Africa/Johannesburg",
            "US/Eastern"
    })
    void shouldAcceptSupportedTimezone(
            String timezone
    ) {

        assertTrue(
                TenantTimezonePolicy.isValid(timezone)
        );

        assertEquals(
                ZoneId.of(timezone),
                TenantTimezonePolicy.resolve(timezone)
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "   ",
            "\t",
            "\n",
            "-03:00",
            "+03:00",
            "+05:30",
            "+05:45",
            "+00:00",
            "Z",
            "GMT",
            "GMT-03:00",
            "UTC-03:00",
            "UTC+03:00",
            "UT",
            "EST",
            "PST",
            "CST",
            "BRT",
            "Etc/UTC",
            "Etc/GMT",
            "Etc/GMT+3",
            "Etc/GMT-3",
            "America/Inexistente",
            "Europe/Inexistente",
            "america/sao_paulo",
            "AMERICA/SAO_PAULO",
            " America/Sao_Paulo",
            "America/Sao_Paulo ",
            "America//Sao_Paulo",
            "America/Sao Paulo",
            "E. South America Standard Time"
    })
    void shouldRejectUnsupportedTimezone(
            String timezone
    ) {

        assertFalse(
                TenantTimezonePolicy.isValid(timezone)
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> TenantTimezonePolicy.resolve(
                                timezone
                        )
                );

        assertEquals(
                TenantTimezonePolicy.validationMessage(),
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectTimezoneExceedingMaximumLength() {

        String timezone = "A".repeat(
                TenantTimezonePolicy.MAX_TIMEZONE_LENGTH + 1
        );

        assertFalse(
                TenantTimezonePolicy.isValid(timezone)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> TenantTimezonePolicy.resolve(timezone)
        );
    }

    @Test
    void shouldPreserveRegionalTimezoneIdentity() {

        ZoneId zone = TenantTimezonePolicy.resolve(
                "America/Sao_Paulo"
        );

        assertEquals(
                "America/Sao_Paulo",
                zone.getId()
        );
    }

    @Test
    void shouldResolveUtcWithoutRegionalOffset() {

        ZoneId zone = TenantTimezonePolicy.resolve(
                "UTC"
        );

        assertEquals(
                ZoneOffset.UTC,
                zone.getRules().getOffset(
                        Instant.parse(
                                "2026-11-30T22:15:03Z"
                        )
                )
        );
    }

    @Test
    void shouldResolveSaoPauloOffset() {

        ZoneId zone = TenantTimezonePolicy.resolve(
                "America/Sao_Paulo"
        );

        Instant instant = Instant.parse(
                "2026-11-30T22:15:03Z"
        );

        assertEquals(
                ZoneOffset.ofHours(-3),
                zone.getRules().getOffset(instant)
        );
    }

    @Test
    void shouldPreserveNewYorkDaylightSavingRules() {

        ZoneId zone = TenantTimezonePolicy.resolve(
                "America/New_York"
        );

        Instant winter = Instant.parse(
                "2026-01-15T12:00:00Z"
        );

        Instant summer = Instant.parse(
                "2026-07-15T12:00:00Z"
        );

        assertEquals(
                ZoneOffset.ofHours(-5),
                zone.getRules().getOffset(winter)
        );

        assertEquals(
                ZoneOffset.ofHours(-4),
                zone.getRules().getOffset(summer)
        );
    }

    @Test
    void shouldSupportNonIntegerHourOffsets() {

        ZoneId zone = TenantTimezonePolicy.resolve(
                "Asia/Kathmandu"
        );

        Instant instant = Instant.parse(
                "2026-11-30T12:00:00Z"
        );

        assertEquals(
                ZoneOffset.ofHoursMinutes(5, 45),
                zone.getRules().getOffset(instant)
        );
    }

    @Test
    void shouldPreserveHistoricalSaoPauloTimezoneRules() {

        ZoneId zone = TenantTimezonePolicy.resolve(
                "America/Sao_Paulo"
        );

        Instant historical = Instant.parse(
                "2018-12-01T12:00:00Z"
        );

        Instant current = Instant.parse(
                "2026-11-30T12:00:00Z"
        );

        assertEquals(
                ZoneOffset.ofHours(-2),
                zone.getRules().getOffset(historical)
        );

        assertEquals(
                ZoneOffset.ofHours(-3),
                zone.getRules().getOffset(current)
        );
    }
}
