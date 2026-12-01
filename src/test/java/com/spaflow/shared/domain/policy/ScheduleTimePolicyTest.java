package com.spaflow.shared.domain.policy;

import com.spaflow.shared.domain.policy.ScheduleTimePolicy.BookingIntervals;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.LocalTimeStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.*;

import static org.junit.jupiter.api.Assertions.*;

class ScheduleTimePolicyTest {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static final ZoneId UTC = ZoneId.of("UTC");

    private static final Instant START = Instant.parse("2026-12-01T17:00:00Z");

    // =====================================================
    // CLASSIFICAÇÃO DE HORÁRIOS LOCAIS
    // =====================================================

    @ParameterizedTest
    @CsvSource({
            "America/Sao_Paulo,2027-03-14T09:00,VALID",
            "America/New_York,2027-03-14T01:30,VALID",
            "America/New_York,2027-03-14T02:00,NONEXISTENT",
            "America/New_York,2027-03-14T02:30,NONEXISTENT",
            "America/New_York,2027-03-14T02:59,NONEXISTENT",
            "America/New_York,2027-03-14T03:00,VALID",
            "America/New_York,2027-11-07T00:30,VALID",
            "America/New_York,2027-11-07T01:00,AMBIGUOUS",
            "America/New_York,2027-11-07T01:30,AMBIGUOUS",
            "America/New_York,2027-11-07T01:59,AMBIGUOUS",
            "America/New_York,2027-11-07T02:00,VALID",
            "Australia/Lord_Howe,2027-10-03T02:15,NONEXISTENT",
            "Australia/Lord_Howe,2027-04-04T01:45,AMBIGUOUS",
            "Pacific/Apia,2011-12-30T12:00,NONEXISTENT",
            "Asia/Kathmandu,2027-01-01T09:00,VALID",
            "UTC,2027-01-01T09:00,VALID"
    })
    void shouldClassifyLocalTime(
            String timezone,
            String localDateTime,
            LocalTimeStatus expected
    ) {

        LocalTimeStatus result =
                ScheduleTimePolicy.classifyLocalTime(
                        LocalDateTime.parse(localDateTime),
                        ZoneId.of(timezone)
                );

        assertEquals(expected, result);
    }

    // =====================================================
    // CONVERSÃO DE HORÁRIOS PARA INSTANTES
    // =====================================================

    @ParameterizedTest
    @CsvSource({
            "America/Sao_Paulo,2027-01-01T09:00,2027-01-01T12:00:00Z",
            "America/New_York,2027-03-14T01:30,2027-03-14T06:30:00Z",
            "America/New_York,2027-03-14T03:30,2027-03-14T07:30:00Z",
            "America/New_York,2027-11-07T00:30,2027-11-07T04:30:00Z",
            "America/New_York,2027-11-07T02:30,2027-11-07T07:30:00Z",
            "Asia/Kathmandu,2027-01-01T09:00,2027-01-01T03:15:00Z",
            "Asia/Tokyo,2027-01-01T09:00,2027-01-01T00:00:00Z",
            "UTC,2027-01-01T09:00,2027-01-01T09:00:00Z"
    })
    void shouldResolveUniqueInstant(
            String timezone,
            String localDateTime,
            String expected
    ) {

        Instant result =
                ScheduleTimePolicy.resolveUniqueInstant(
                        LocalDateTime.parse(localDateTime),
                        ZoneId.of(timezone)
                ).orElseThrow();

        assertEquals(
                Instant.parse(expected),
                result
        );
    }

    @ParameterizedTest
    @CsvSource({
            "America/New_York,2027-03-14T02:00",
            "America/New_York,2027-03-14T02:30",
            "America/New_York,2027-11-07T01:00",
            "America/New_York,2027-11-07T01:30",
            "Australia/Lord_Howe,2027-10-03T02:15",
            "Australia/Lord_Howe,2027-04-04T01:45",
            "Pacific/Apia,2011-12-30T12:00"
    })
    void shouldNotResolveNonUniqueLocalTime(
            String timezone,
            String localDateTime
    ) {

        assertTrue(
                ScheduleTimePolicy.resolveUniqueInstant(
                        LocalDateTime.parse(localDateTime),
                        ZoneId.of(timezone)
                ).isEmpty()
        );
    }

    @Test
    void shouldResolveSeparateDateAndTime() {

        Instant result =
                ScheduleTimePolicy.resolveUniqueInstant(
                        LocalDate.of(2027, 1, 1),
                        LocalTime.of(9, 0),
                        SAO_PAULO
                ).orElseThrow();

        assertEquals(
                Instant.parse("2027-01-01T12:00:00Z"),
                result
        );
    }

    // =====================================================
    // DATA COMERCIAL DO TENANT
    // =====================================================

    @ParameterizedTest
    @CsvSource({
            "America/Sao_Paulo,2027-01-01T01:00:00Z,2026-12-31",
            "America/Sao_Paulo,2027-01-01T03:00:00Z,2027-01-01",
            "Asia/Tokyo,2026-12-31T15:00:00Z,2027-01-01",
            "America/New_York,2027-01-01T04:59:00Z,2026-12-31",
            "America/New_York,2027-01-01T05:00:00Z,2027-01-01",
            "Asia/Kathmandu,2026-12-31T18:15:00Z,2027-01-01",
            "UTC,2027-01-01T00:00:00Z,2027-01-01"
    })
    void shouldResolveBusinessDate(
            String timezone,
            String instant,
            String expected
    ) {

        assertEquals(
                LocalDate.parse(expected),
                ScheduleTimePolicy.businessDate(
                        Instant.parse(instant),
                        ZoneId.of(timezone)
                )
        );
    }

    // =====================================================
    // LIMITES ABSOLUTOS DOS DIAS
    // =====================================================

    @ParameterizedTest
    @CsvSource({
            "America/Sao_Paulo,2027-01-01,1440",
            "UTC,2027-01-01,1440",
            "America/New_York,2027-03-14,1380",
            "America/New_York,2027-11-07,1500",
            "Australia/Lord_Howe,2027-10-03,1410",
            "Australia/Lord_Howe,2027-04-04,1470",
            "Pacific/Apia,2011-12-30,0",
            "Pacific/Apia,2011-12-29,1440",
            "Pacific/Apia,2011-12-31,1440",
            "America/Sao_Paulo,2018-11-04,1380",
            "America/Sao_Paulo,2019-02-16,1500",
            "Asia/Kathmandu,2027-01-01,1440"
    })
    void shouldCalculateActualDayDuration(
            String timezone,
            String date,
            long expectedMinutes
    ) {

        InstantInterval interval =
                ScheduleTimePolicy.dayInterval(
                        LocalDate.parse(date),
                        ZoneId.of(timezone)
                );

        assertEquals(
                expectedMinutes,
                interval.duration().toMinutes()
        );
    }

    @Test
    void shouldCalculateSaoPauloDayBoundaries() {

        InstantInterval interval =
                ScheduleTimePolicy.dayInterval(
                        LocalDate.of(2027, 1, 1),
                        SAO_PAULO
                );

        assertAll(
                () -> assertEquals(
                        Instant.parse("2027-01-01T03:00:00Z"),
                        interval.start()
                ),
                () -> assertEquals(
                        Instant.parse("2027-01-02T03:00:00Z"),
                        interval.end()
                )
        );
    }

    @Test
    void shouldCalculateSpringForwardDayBoundaries() {

        InstantInterval interval =
                ScheduleTimePolicy.dayInterval(
                        LocalDate.of(2027, 3, 14),
                        NEW_YORK
                );

        assertAll(
                () -> assertEquals(
                        Instant.parse("2027-03-14T05:00:00Z"),
                        interval.start()
                ),
                () -> assertEquals(
                        Instant.parse("2027-03-15T04:00:00Z"),
                        interval.end()
                )
        );
    }

    @Test
    void shouldCalculateFallBackDayBoundaries() {

        InstantInterval interval =
                ScheduleTimePolicy.dayInterval(
                        LocalDate.of(2027, 11, 7),
                        NEW_YORK
                );

        assertAll(
                () -> assertEquals(
                        Instant.parse("2027-11-07T04:00:00Z"),
                        interval.start()
                ),
                () -> assertEquals(
                        Instant.parse("2027-11-08T05:00:00Z"),
                        interval.end()
                )
        );
    }

    @Test
    void shouldDetectNonexistentDate() {

        assertFalse(
                ScheduleTimePolicy.isExistingDate(
                        LocalDate.of(2011, 12, 30),
                        ZoneId.of("Pacific/Apia")
                )
        );
    }

    @Test
    void shouldDetectExistingDateWithMidnightTransition() {

        assertTrue(
                ScheduleTimePolicy.isExistingDate(
                        LocalDate.of(2018, 11, 4),
                        SAO_PAULO
                )
        );
    }

    @Test
    void shouldPreserveContinuousAdjacentDayBoundaries() {

        LocalDate date = LocalDate.of(2027, 3, 14);

        InstantInterval first =
                ScheduleTimePolicy.dayInterval(
                        date,
                        NEW_YORK
                );

        InstantInterval second =
                ScheduleTimePolicy.dayInterval(
                        date.plusDays(1),
                        NEW_YORK
                );

        assertEquals(
                first.end(),
                second.start()
        );

        assertFalse(first.overlaps(second));
    }

    // =====================================================
    // EXPEDIENTES
    // =====================================================

    @ParameterizedTest
    @CsvSource({
            "America/Sao_Paulo,2027-01-01,09:00,18:00,540",
            "America/New_York,2027-03-14,00:00,04:00,180",
            "America/New_York,2027-11-07,00:00,04:00,300",
            "Australia/Lord_Howe,2027-10-03,00:00,04:00,210",
            "Australia/Lord_Howe,2027-04-04,00:00,04:00,270",
            "Asia/Kathmandu,2027-01-01,09:00,18:00,540"
    })
    void shouldResolveWorkingWindowUsingActualDuration(
            String timezone,
            String date,
            String start,
            String end,
            long expectedMinutes
    ) {

        InstantInterval interval =
                ScheduleTimePolicy.resolveWorkingWindow(
                        LocalDate.parse(date),
                        LocalTime.parse(start),
                        LocalTime.parse(end),
                        ZoneId.of(timezone)
                ).orElseThrow();

        assertEquals(
                expectedMinutes,
                interval.duration().toMinutes()
        );
    }

    @ParameterizedTest
    @CsvSource({
            "America/New_York,2027-03-14,02:00,04:00",
            "America/New_York,2027-03-14,00:00,02:30",
            "America/New_York,2027-11-07,01:00,04:00",
            "America/New_York,2027-11-07,00:00,01:30",
            "Australia/Lord_Howe,2027-10-03,02:15,04:00",
            "Australia/Lord_Howe,2027-04-04,01:45,04:00",
            "Pacific/Apia,2011-12-30,09:00,18:00"
    })
    void shouldRejectWorkingWindowWithNonUniqueBoundary(
            String timezone,
            String date,
            String start,
            String end
    ) {

        assertTrue(
                ScheduleTimePolicy.resolveWorkingWindow(
                        LocalDate.parse(date),
                        LocalTime.parse(start),
                        LocalTime.parse(end),
                        ZoneId.of(timezone)
                ).isEmpty()
        );
    }

    @ParameterizedTest
    @CsvSource({
            "09:00,09:00",
            "18:00,09:00",
            "22:00,02:00"
    })
    void shouldRejectInvalidWorkingWindow(
            String start,
            String end
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> ScheduleTimePolicy.resolveWorkingWindow(
                        LocalDate.of(2027, 1, 1),
                        LocalTime.parse(start),
                        LocalTime.parse(end),
                        SAO_PAULO
                )
        );
    }

    // =====================================================
    // DURAÇÃO E BUFFERS
    // =====================================================

    @ParameterizedTest
    @CsvSource({
            "5,0,0,5",
            "60,0,0,60",
            "60,15,30,105",
            "120,30,30,180",
            "480,0,0,480",
            "480,240,240,960",
            "5,240,240,485",
            "60,240,0,300",
            "60,0,240,300"
    })
    void shouldCalculateBookingIntervals(
            int duration,
            int before,
            int after,
            long expectedTotal
    ) {

        BookingIntervals intervals =
                ScheduleTimePolicy.bookingIntervals(
                        START,
                        duration,
                        before,
                        after
                );

        assertAll(
                () -> assertEquals(
                        START,
                        intervals.service().start()
                ),
                () -> assertEquals(
                        START.plusSeconds(duration * 60L),
                        intervals.service().end()
                ),
                () -> assertEquals(
                        START.minusSeconds(before * 60L),
                        intervals.occupied().start()
                ),
                () -> assertEquals(
                        START.plusSeconds(
                                (duration + after) * 60L
                        ),
                        intervals.occupied().end()
                ),
                () -> assertEquals(
                        expectedTotal,
                        intervals.occupied()
                                .duration()
                                .toMinutes()
                ),
                () -> assertTrue(
                        intervals.occupied()
                                .covers(intervals.service())
                )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "4,0,0",
            "481,0,0",
            "0,0,0",
            "-1,0,0",
            "60,-1,0",
            "60,241,0",
            "60,0,-1",
            "60,0,241",
            "2147483647,0,0",
            "60,2147483647,0",
            "60,0,2147483647"
    })
    void shouldRejectInvalidBookingDuration(
            int duration,
            int before,
            int after
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> ScheduleTimePolicy.bookingIntervals(
                        START,
                        duration,
                        before,
                        after
                )
        );
    }

    @Test
    void shouldPreserveActualDurationDuringSpringForward() {

        Instant start =
                Instant.parse("2027-03-14T06:30:00Z");

        BookingIntervals intervals =
                ScheduleTimePolicy.bookingIntervals(
                        start,
                        60,
                        15,
                        30
                );

        assertAll(
                () -> assertEquals(
                        LocalTime.of(1, 30),
                        intervals.service().start()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                ),
                () -> assertEquals(
                        LocalTime.of(3, 30),
                        intervals.service().end()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                ),
                () -> assertEquals(
                        Duration.ofMinutes(60),
                        intervals.service().duration()
                ),
                () -> assertEquals(
                        Duration.ofMinutes(105),
                        intervals.occupied().duration()
                ),
                () -> assertEquals(
                        LocalTime.of(1, 15),
                        intervals.occupied().start()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                ),
                () -> assertEquals(
                        LocalTime.of(4, 0),
                        intervals.occupied().end()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                )
        );
    }

    @Test
    void shouldPreserveActualDurationDuringFallBack() {

        Instant start =
                Instant.parse("2027-11-07T04:30:00Z");

        BookingIntervals intervals =
                ScheduleTimePolicy.bookingIntervals(
                        start,
                        180,
                        15,
                        30
                );

        assertAll(
                () -> assertEquals(
                        LocalTime.of(0, 30),
                        intervals.service().start()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                ),
                () -> assertEquals(
                        LocalTime.of(2, 30),
                        intervals.service().end()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                ),
                () -> assertEquals(
                        Duration.ofMinutes(180),
                        intervals.service().duration()
                ),
                () -> assertEquals(
                        Duration.ofMinutes(225),
                        intervals.occupied().duration()
                )
        );
    }

    @Test
    void shouldCalculateBufferAcrossSpringForwardTransition() {

        Instant start =
                Instant.parse("2027-03-14T07:15:00Z");

        BookingIntervals intervals =
                ScheduleTimePolicy.bookingIntervals(
                        start,
                        30,
                        30,
                        0
                );

        assertAll(
                () -> assertEquals(
                        LocalTime.of(3, 15),
                        intervals.service().start()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                ),
                () -> assertEquals(
                        LocalTime.of(1, 45),
                        intervals.occupied().start()
                                .atZone(NEW_YORK)
                                .toLocalTime()
                ),
                () -> assertEquals(
                        Duration.ofMinutes(30),
                        Duration.between(
                                intervals.occupied().start(),
                                intervals.service().start()
                        )
                )
        );
    }

    @Test
    void shouldCalculateOccupationAcrossMidnight() {

        Instant start =
                Instant.parse("2027-01-02T02:30:00Z");

        BookingIntervals intervals =
                ScheduleTimePolicy.bookingIntervals(
                        start,
                        60,
                        30,
                        30
                );

        assertAll(
                () -> assertEquals(
                        LocalDate.of(2027, 1, 1),
                        ScheduleTimePolicy.businessDate(
                                intervals.occupied().start(),
                                SAO_PAULO
                        )
                ),
                () -> assertEquals(
                        LocalDate.of(2027, 1, 2),
                        ScheduleTimePolicy.businessDate(
                                intervals.occupied().end(),
                                SAO_PAULO
                        )
                ),
                () -> assertEquals(
                        Duration.ofMinutes(120),
                        intervals.occupied().duration()
                )
        );
    }

    // =====================================================
    // ALINHAMENTO À GRADE DE SLOTS
    // =====================================================

    @ParameterizedTest
    @CsvSource({
            "2027-01-01T09:00:00,15,2027-01-01T09:00:00",
            "2027-01-01T09:01:00,15,2027-01-01T09:15:00",
            "2027-01-01T09:14:59,15,2027-01-01T09:15:00",
            "2027-01-01T09:15:00,15,2027-01-01T09:15:00",
            "2027-01-01T09:15:01,15,2027-01-01T09:30:00",
            "2027-01-01T09:15:00.000000001,15,2027-01-01T09:30:00",
            "2027-01-01T09:02:00,5,2027-01-01T09:05:00",
            "2027-01-01T09:00:00,120,2027-01-01T10:00:00",
            "2027-01-01T23:59:00,15,2027-01-02T00:00:00",
            "2027-01-01T23:59:59,5,2027-01-02T00:00:00",
            "2027-01-01T00:00:00,15,2027-01-01T00:00:00",
            "2027-01-01T00:01:00,7,2027-01-01T00:07:00",
            "2027-01-01T23:59:00,7,2027-01-02T00:00:00"
    })
    void shouldAlignToLocalSlotGrid(
            String candidate,
            int step,
            String expected
    ) {

        assertEquals(
                LocalDateTime.parse(expected),
                ScheduleTimePolicy.alignToSlotGrid(
                        LocalDateTime.parse(candidate),
                        step
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            4,
            121,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidSlotStep(int step) {

        assertThrows(
                IllegalArgumentException.class,
                () -> ScheduleTimePolicy.alignToSlotGrid(
                        LocalDateTime.of(
                                2027, 1, 1, 9, 0
                        ),
                        step
                )
        );
    }

    // =====================================================
    // OPERAÇÕES ENTRE INTERVALOS
    // =====================================================

    @Test
    void shouldIncludeStartAndExcludeEnd() {

        InstantInterval interval =
                interval(0, 60);

        assertAll(
                () -> assertTrue(
                        interval.contains(START)
                ),
                () -> assertTrue(
                        interval.contains(
                                START.plusSeconds(3599)
                        )
                ),
                () -> assertFalse(
                        interval.contains(
                                START.plusSeconds(3600)
                        )
                ),
                () -> assertFalse(
                        interval.contains(
                                START.minusNanos(1)
                        )
                )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "0,60,60,120,false",
            "0,60,30,90,true",
            "0,60,0,60,true",
            "0,60,15,30,true",
            "0,60,-30,0,false",
            "0,60,-30,30,true",
            "0,60,61,120,false",
            "0,60,30,30,false",
            "30,30,0,60,false"
    })
    void shouldDetectIntervalOverlap(
            long firstStart,
            long firstEnd,
            long secondStart,
            long secondEnd,
            boolean expected
    ) {

        InstantInterval first =
                interval(firstStart, firstEnd);

        InstantInterval second =
                interval(secondStart, secondEnd);

        assertAll(
                () -> assertEquals(
                        expected,
                        first.overlaps(second)
                ),
                () -> assertEquals(
                        expected,
                        second.overlaps(first)
                )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "0,60,0,60,true",
            "0,60,15,45,true",
            "0,60,0,30,true",
            "0,60,30,60,true",
            "0,60,-1,30,false",
            "0,60,30,61,false",
            "0,60,60,120,false",
            "0,60,30,30,true"
    })
    void shouldDetectIntervalCoverage(
            long firstStart,
            long firstEnd,
            long secondStart,
            long secondEnd,
            boolean expected
    ) {

        assertEquals(
                expected,
                interval(firstStart, firstEnd)
                        .covers(
                                interval(
                                        secondStart,
                                        secondEnd
                                )
                        )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "0,60,30,90,30,60",
            "0,60,15,45,15,45",
            "0,60,-30,30,0,30",
            "0,60,0,60,0,60"
    })
    void shouldCalculateIntervalIntersection(
            long firstStart,
            long firstEnd,
            long secondStart,
            long secondEnd,
            long expectedStart,
            long expectedEnd
    ) {

        InstantInterval result =
                interval(firstStart, firstEnd)
                        .intersection(
                                interval(
                                        secondStart,
                                        secondEnd
                                )
                        )
                        .orElseThrow();

        assertEquals(
                interval(expectedStart, expectedEnd),
                result
        );
    }

    @Test
    void shouldNotIntersectAdjacentIntervals() {

        assertTrue(
                interval(0, 60)
                        .intersection(
                                interval(60, 120)
                        )
                        .isEmpty()
        );
    }

    @Test
    void shouldNotIntersectEmptyInterval() {

        assertTrue(
                interval(0, 60)
                        .intersection(
                                interval(30, 30)
                        )
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectReversedInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> interval(60, 0)
        );
    }

    @Test
    void shouldAcceptEmptyInterval() {

        InstantInterval interval =
                interval(0, 0);

        assertAll(
                () -> assertTrue(interval.isEmpty()),
                () -> assertEquals(
                        Duration.ZERO,
                        interval.duration()
                ),
                () -> assertFalse(
                        interval.contains(START)
                )
        );
    }

    @Test
    void shouldRejectBookingWithEmptyServiceInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingIntervals(
                        interval(30, 30),
                        interval(0, 60)
                )
        );
    }

    @Test
    void shouldRejectBookingWithEmptyOccupiedInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingIntervals(
                        interval(0, 60),
                        interval(0, 0)
                )
        );
    }

    @Test
    void shouldRejectOccupiedIntervalNotCoveringService() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingIntervals(
                        interval(0, 60),
                        interval(15, 45)
                )
        );
    }

    // =====================================================
    // VALIDAÇÕES DE ARGUMENTOS
    // =====================================================

    @Test
    void shouldRejectNullArguments() {

        LocalDate date = LocalDate.of(2027, 1, 1);

        LocalDateTime dateTime =
                date.atTime(9, 0);

        assertAll(
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.classifyLocalTime(
                                null,
                                UTC
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.classifyLocalTime(
                                dateTime,
                                null
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.resolveUniqueInstant(
                                null,
                                UTC
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.resolveUniqueInstant(
                                dateTime,
                                null
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.businessDate(
                                null,
                                UTC
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.businessDate(
                                START,
                                null
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.dayInterval(
                                null,
                                UTC
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.dayInterval(
                                date,
                                null
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.bookingIntervals(
                                null,
                                60,
                                0,
                                0
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> ScheduleTimePolicy.alignToSlotGrid(
                                null,
                                15
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> new InstantInterval(
                                null,
                                START
                        )
                ),
                () -> assertThrows(
                        NullPointerException.class,
                        () -> new InstantInterval(
                                START,
                                null
                        )
                )
        );
    }

    private InstantInterval interval(
            long startMinutes,
            long endMinutes
    ) {

        return new InstantInterval(
                START.plusSeconds(startMinutes * 60L),
                START.plusSeconds(endMinutes * 60L)
        );
    }
}
