package com.spaflow.booking.support;

import com.spaflow.shared.domain.policy.TenantTimezonePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduleTestTimezoneSupportTest {

    @ParameterizedTest
    @MethodSource("referenceTimes")
    void shouldResolveValidRegionalTimezone(
            Instant referenceTime
    ) {

        ZoneId zone =
                ScheduleTestTimezoneSupport
                        .resolveNoonTimezone(referenceTime);

        assertThat(
                TenantTimezonePolicy.isValid(zone.getId())
        ).isTrue();

        assertThat(
                referenceTime.atZone(zone).getHour()
        ).isEqualTo(12);

        assertThat(zone)
                .isNotInstanceOf(ZoneOffset.class);

        assertThat(
                zone.getRules().getOffset(
                        referenceTime.minusSeconds(86_400)
                )
        ).isEqualTo(
                zone.getRules().getOffset(referenceTime)
        );

        assertThat(
                zone.getRules().getOffset(
                        referenceTime.plusSeconds(172_800)
                )
        ).isEqualTo(
                zone.getRules().getOffset(referenceTime)
        );
    }

    @Test
    void shouldResolveTimezoneDeterministically() {

        Instant referenceTime =
                Instant.parse("2026-12-01T01:30:00Z");

        ZoneId first =
                ScheduleTestTimezoneSupport
                        .resolveNoonTimezone(referenceTime);

        ZoneId second =
                ScheduleTestTimezoneSupport
                        .resolveNoonTimezone(referenceTime);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void shouldRejectNullReferenceTime() {

        assertThatThrownBy(() ->
                ScheduleTestTimezoneSupport
                        .resolveNoonTimezone(null)
        ).isInstanceOf(NullPointerException.class);
    }

    static Stream<Arguments> referenceTimes() {

        return Stream.of(
                LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 8),
                LocalDate.of(2026, 6, 15),
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 15)
        ).flatMap(date ->
                IntStream.range(0, 24)
                        .mapToObj(hour ->
                                Arguments.of(
                                        date.atTime(hour, 30)
                                                .toInstant(
                                                        ZoneOffset.UTC
                                                )
                                )
                        )
        );
    }
}
