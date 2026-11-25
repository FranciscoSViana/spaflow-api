package com.spaflow.customer.adapter.out.notification.sms;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class SmsRetryAfterParserTest {

    private static final Instant NOW =
            Instant.parse("2026-11-24T16:00:00Z");

    @Test
    void shouldParseSeconds() {

        assertThat(
                SmsRetryAfterParser.parse("10", NOW)
        ).contains(Duration.ofSeconds(10));
    }

    @Test
    void shouldParseZeroSeconds() {

        assertThat(
                SmsRetryAfterParser.parse("0", NOW)
        ).contains(Duration.ZERO);
    }

    @Test
    void shouldParseHttpDate() {

        assertThat(
                SmsRetryAfterParser.parse(

                        "Tue, 24 Nov 2026 16:00:30 GMT",

                        NOW
                )
        ).contains(Duration.ofSeconds(30));
    }

    @Test
    void shouldTreatPastDateAsZeroDelay() {

        assertThat(
                SmsRetryAfterParser.parse(

                        "Tue, 24 Nov 2026 15:59:00 GMT",

                        NOW
                )
        ).contains(Duration.ZERO);
    }

    @Test
    void shouldIgnoreInvalidValue() {

        assertThat(
                SmsRetryAfterParser.parse("invalid", NOW)
        ).isEmpty();
    }

    @Test
    void shouldIgnoreNegativeSeconds() {

        assertThat(
                SmsRetryAfterParser.parse("-10", NOW)
        ).isEmpty();
    }

    @Test
    void shouldIgnoreMissingHeader() {

        assertThat(
                SmsRetryAfterParser.parse(null, NOW)
        ).isEmpty();
    }

    @Test
    void shouldIgnoreBlankHeader() {

        assertThat(
                SmsRetryAfterParser.parse("  ", NOW)
        ).isEmpty();
    }

    @Test
    void shouldLimitExcessiveSeconds() {

        assertThat(
                SmsRetryAfterParser.parse(

                        "999999999999999999999999999999",

                        NOW
                )
        ).contains(Duration.ofDays(365));
    }

    @Test
    void shouldLimitExcessiveHttpDate() {

        assertThat(
                SmsRetryAfterParser.parse(

                        "Fri, 24 Nov 2028 16:00:00 GMT",

                        NOW
                )
        ).contains(Duration.ofDays(365));
    }

    @Test
    void shouldTrimHeaderValue() {

        assertThat(
                SmsRetryAfterParser.parse(" 10 ", NOW)
        ).contains(Duration.ofSeconds(10));
    }
}
