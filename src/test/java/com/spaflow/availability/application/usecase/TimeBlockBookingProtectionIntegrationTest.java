package com.spaflow.availability.application.usecase;

import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TimeBlockBookingProtectionIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private AvailabilityApplicationService service;

    @Test
    void shouldRejectProfessionalBlockWithActiveBooking()
            throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        assertThatThrownBy(() ->
                service.addBlock(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        fixture.start(),
                        fixture.start().plusSeconds(3600),
                        "Indisponibilidade"
                )
        ).isInstanceOfSatisfying(
                TimeBlockBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(booking.bookingId())
        );

        assertNoBlocks(fixture.tenantId());

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldRejectSpaBlockWithActiveBooking()
            throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        assertThatThrownBy(() ->
                service.addBlock(
                        fixture.tenantId(),
                        null,
                        fixture.start().minusSeconds(1800),
                        fixture.start().plusSeconds(7200),
                        "Manutenção geral"
                )
        ).isInstanceOfSatisfying(
                TimeBlockBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(booking.bookingId())
        );

        assertNoBlocks(fixture.tenantId());

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldAllowBlockWithoutBookings() {

        Fixture fixture = createFixture();

        var block = service.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start(),
                fixture.start().plusSeconds(3600),
                "Manutenção"
        );

        assertThat(block.id()).isNotNull();

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(1L);
    }

    @Test
    void shouldAllowBlockStartingAtOccupiedEnd()
            throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        Instant occupiedEnd = jdbc.queryForObject(
                """
                        SELECT occupied_end_at
                        FROM appointments
                        WHERE id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("occupied_end_at")
                                .toInstant(),
                booking.bookingId()
        );

        var block = service.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                occupiedEnd,
                occupiedEnd.plusSeconds(1800),
                "Intervalo"
        );

        assertThat(block.start())
                .isEqualTo(occupiedEnd);

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(1L);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldAllowBlockEndingAtOccupiedStart()
            throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        Instant occupiedStart = jdbc.queryForObject(
                """
                        SELECT occupied_start_at
                        FROM appointments
                        WHERE id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("occupied_start_at")
                                .toInstant(),
                booking.bookingId()
        );

        var block = service.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                occupiedStart.minusSeconds(1800),
                occupiedStart,
                "Preparação"
        );

        assertThat(block.end())
                .isEqualTo(occupiedStart);

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(1L);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldIgnoreBookingsFromAnotherTenant()
            throws Exception {

        Fixture firstTenant = createFixture();

        var booking = createPublicBooking(firstTenant);

        Fixture secondTenant = createFixture();

        var block = service.addBlock(
                secondTenant.tenantId(),
                null,
                firstTenant.start(),
                firstTenant.start().plusSeconds(3600),
                "Manutenção geral"
        );

        assertThat(block.tenantId())
                .isEqualTo(secondTenant.tenantId());

        assertThat(countBlocks(secondTenant.tenantId()))
                .isEqualTo(1L);

        assertBookingStillActive(booking.bookingId());
    }

    private Long countBlocks(UUID tenantId) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM availability_blocks
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );
    }

    private void assertNoBlocks(UUID tenantId) {

        assertThat(countBlocks(tenantId))
                .isZero();
    }

    private void assertBookingStillActive(
            UUID bookingId
    ) {

        String status = jdbc.queryForObject(
                """
                        SELECT status::text
                        FROM appointments
                        WHERE id = ?
                        """,
                String.class,
                bookingId
        );

        assertThat(status).isIn(
                "PENDING_CONFIRMATION",
                "CONFIRMED"
        );
    }
}
