package com.spaflow.booking.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public final class BookingExpirationAuditTestSupport {

    private final JdbcTemplate jdbc;

    public BookingExpirationAuditTestSupport(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc);
    }

    public Instant databaseNow() {

        OffsetDateTime result = jdbc.queryForObject(
                "SELECT clock_timestamp()",
                OffsetDateTime.class
        );

        assertNotNull(result);

        return result.toInstant();
    }

    public BookingState readBooking(
            UUID tenantId,
            UUID bookingId
    ) {

        List<BookingState> rows = jdbc.query("""
                        SELECT
                            status,
                            updated_at,
                            expires_at,
                            schedule_revision
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                (rs, rowNum) -> {

                    OffsetDateTime expiresAt =
                            rs.getObject(
                                    "expires_at",
                                    OffsetDateTime.class
                            );

                    return new BookingState(
                            rs.getString("status"),
                            rs.getObject(
                                    "updated_at",
                                    OffsetDateTime.class
                            ).toInstant(),
                            expiresAt == null
                                    ? null
                                    : expiresAt.toInstant(),
                            rs.getLong("schedule_revision")
                    );
                },
                tenantId,
                bookingId
        );

        assertEquals(
                1,
                rows.size(),
                "Deve existir exatamente um agendamento."
        );

        return rows.getFirst();
    }

    public Instant assertExpirationAudit(
            UUID tenantId,
            UUID bookingId
    ) {

        BookingState booking = readBooking(
                tenantId,
                bookingId
        );

        assertEquals(
                "EXPIRED",
                booking.status()
        );

        List<ExpirationHistory> histories =
                jdbc.query("""
                                SELECT
                                    tenant_id,
                                    appointment_id,
                                    previous_status,
                                    new_status,
                                    changed_by,
                                    actor_type,
                                    actor_customer_id,
                                    changed_at,
                                    reason
                                FROM appointment_status_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                  AND new_status = 'EXPIRED'
                                """,
                        (rs, rowNum) ->
                                new ExpirationHistory(
                                        rs.getObject(
                                                "tenant_id",
                                                UUID.class
                                        ),
                                        rs.getObject(
                                                "appointment_id",
                                                UUID.class
                                        ),
                                        rs.getString(
                                                "previous_status"
                                        ),
                                        rs.getString(
                                                "new_status"
                                        ),
                                        rs.getObject(
                                                "changed_by",
                                                UUID.class
                                        ),
                                        rs.getString(
                                                "actor_type"
                                        ),
                                        rs.getObject(
                                                "actor_customer_id",
                                                UUID.class
                                        ),
                                        rs.getObject(
                                                "changed_at",
                                                OffsetDateTime.class
                                        ).toInstant(),
                                        rs.getString("reason")
                                ),
                        tenantId,
                        bookingId
                );

        assertEquals(
                1,
                histories.size(),
                "A expiração deve possuir exatamente um histórico."
        );

        ExpirationHistory history = histories.getFirst();

        assertAll(
                () -> assertEquals(
                        tenantId,
                        history.tenantId()
                ),

                () -> assertEquals(
                        bookingId,
                        history.bookingId()
                ),

                () -> assertEquals(
                        "PENDING_CONFIRMATION",
                        history.previousStatus()
                ),

                () -> assertEquals(
                        "EXPIRED",
                        history.newStatus()
                ),

                () -> assertEquals(
                        "SYSTEM",
                        history.actorType()
                ),

                () -> assertNull(
                        history.changedBy()
                ),

                () -> assertNull(
                        history.actorCustomerId()
                ),

                () -> assertEquals(
                        "Prazo de confirmação expirado automaticamente.",
                        history.reason()
                ),

                () -> assertEquals(
                        booking.updatedAt(),
                        history.changedAt(),
                        "O histórico deve preservar exatamente "
                                + "o timestamp da transição."
                ),

                () -> assertEquals(
                        0,
                        history.changedAt().getNano() % 1_000,
                        "O timestamp deve respeitar a precisão "
                                + "de microssegundos do PostgreSQL."
                ),

                () -> assertNotNull(
                        booking.expiresAt()
                )
        );

        assertFalse(
                history.changedAt().isBefore(
                        booking.expiresAt()
                ),
                "A transição não pode ocorrer antes do vencimento."
        );

        return history.changedAt();
    }

    public void assertNoExpirationHistory(
            UUID tenantId,
            UUID bookingId
    ) {

        Long count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                          AND new_status = 'EXPIRED'
                        """,
                Long.class,
                tenantId,
                bookingId
        );

        assertNotNull(count);

        assertEquals(
                0L,
                count.longValue(),
                "Não deve existir histórico de expiração."
        );
    }

    public void assertUnchanged(
            UUID tenantId,
            UUID bookingId,
            BookingState expected
    ) {

        assertEquals(
                expected,
                readBooking(tenantId, bookingId),
                "O estado temporal do agendamento "
                        + "deve permanecer inalterado."
        );

        assertNoExpirationHistory(
                tenantId,
                bookingId
        );
    }

    public record BookingState(
            String status,
            Instant updatedAt,
            Instant expiresAt,
            long scheduleRevision
    ) {
    }

    private record ExpirationHistory(
            UUID tenantId,
            UUID bookingId,
            String previousStatus,
            String newStatus,
            UUID changedBy,
            String actorType,
            UUID actorCustomerId,
            Instant changedAt,
            String reason
    ) {
    }
}
