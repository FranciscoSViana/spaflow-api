package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CancelPublicBookingUseCaseTest {

    private static final Instant DATABASE_TIME = Instant.parse("2026-12-01T12:00:00.123456Z");

    private static final Instant CANCELLED_AT = DATABASE_TIME.plusMillis(20);

    private static final String SLUG = "spa-da-lu";

    private static final String RAW_TOKEN = "A".repeat(43);

    @Mock
    private FindPublicTenantUseCase tenantFinder;

    @Mock
    private AuthorizePublicBookingAccessUseCase authorization;

    @Mock
    private BookingRepositoryPort bookings;

    @Mock
    private BookingPolicyRepositoryPort policies;

    @Mock
    private RecordBookingStatusHistoryUseCase history;

    @Mock
    private PublicBookingAccessRateLimitService rateLimit;

    @Mock
    private DatabaseTimePort databaseTime;

    @InjectMocks
    private CancelPublicBookingUseCase useCase;

    private UUID tenantId;

    private UUID bookingId;

    private UUID customerId;

    private Booking booking;

    private BookingPolicy policy;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();

        bookingId = UUID.randomUUID();

        customerId = UUID.randomUUID();

        booking = mock(Booking.class);

        policy = BookingPolicy.defaults();
    }

    @Test
    void shouldCancelConfirmedBookingWithDatabaseTimestamp() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(1800)
        );

        prepareFutureStart();

        prepareSuccessfulCancellation(
                BookingStatus.CONFIRMED
        );

        var result = useCase.execute(
                SLUG,
                bookingId,
                RAW_TOKEN,
                "   Imprevisto pessoal   "
        );

        assertEquals(bookingId, result.bookingId());

        assertEquals(
                BookingStatus.CANCELLED,
                result.status()
        );

        assertEquals(
                PublicBookingActions.unavailable(),
                result.actions()
        );

        verify(history).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.customer(customerId),
                "Imprevisto pessoal",
                CANCELLED_AT
        );
    }

    @Test
    void shouldCancelValidPendingBooking() {

        prepareBooking(
                BookingStatus.PENDING_CONFIRMATION,
                DATABASE_TIME.plusSeconds(1800)
        );

        prepareFutureStart();

        when(booking.expiresAt())
                .thenReturn(
                        DATABASE_TIME.plusSeconds(300)
                );

        prepareSuccessfulCancellation(
                BookingStatus.PENDING_CONFIRMATION
        );

        useCase.execute(
                SLUG,
                bookingId,
                RAW_TOKEN,
                null
        );

        verify(history).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CANCELLED,
                BookingActor.customer(customerId),
                null,
                CANCELLED_AT
        );
    }

    @Test
    void shouldNormalizeBlankReasonToNull() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(1800)
        );

        prepareFutureStart();

        prepareSuccessfulCancellation(
                BookingStatus.CONFIRMED
        );

        useCase.execute(
                SLUG,
                bookingId,
                RAW_TOKEN,
                "    "
        );

        verify(history).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.customer(customerId),
                null,
                CANCELLED_AT
        );
    }

    @Test
    void shouldRejectReasonLongerThan500Characters() {

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        SLUG,
                        bookingId,
                        RAW_TOKEN,
                        "A".repeat(501)
                )
        );

        verifyNoInteractions(
                tenantFinder,
                authorization,
                bookings,
                policies,
                history,
                rateLimit,
                databaseTime
        );
    }

    @Test
    void shouldReturnIdempotentResultWithoutNewHistory() {

        prepareBooking(
                BookingStatus.CANCELLED,
                DATABASE_TIME.plusSeconds(1800)
        );

        var result = useCase.execute(
                SLUG,
                bookingId,
                RAW_TOKEN,
                "Novo motivo"
        );

        assertEquals(
                BookingStatus.CANCELLED,
                result.status()
        );

        assertEquals(
                PublicBookingActions.unavailable(),
                result.actions()
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectExpiredCredentialAfterBookingLock() {

        prepareContext(DATABASE_TIME);

        assertUnauthorized();

        assertNoMutation();
    }

    @Test
    void shouldRejectExpiredCredentialEvenForCancelledBooking() {

        prepareContext(
                DATABASE_TIME.minusSeconds(1)
        );

        assertUnauthorized();

        assertNoMutation();
    }

    @Test
    void shouldRejectCredentialExpiredAtSqlTransition() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                CANCELLED_AT
        );

        prepareFutureStart();

        when(bookings.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.of(CANCELLED_AT));

        assertUnauthorized();

        verify(bookings).cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        );

        verifyNoInteractions(history);
    }

    @Test
    void shouldRejectExpiredPendingBooking() {

        prepareBooking(
                BookingStatus.PENDING_CONFIRMATION,
                DATABASE_TIME.plusSeconds(1800)
        );

        when(booking.expiresAt())
                .thenReturn(DATABASE_TIME);

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        SLUG,
                        bookingId,
                        RAW_TOKEN,
                        null
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectCancellationAfterAppointmentStarts() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(1800)
        );

        when(booking.start())
                .thenReturn(DATABASE_TIME);

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        SLUG,
                        bookingId,
                        RAW_TOKEN,
                        null
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectCancellationWithinMinimumNotice() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(1800)
        );

        when(booking.start())
                .thenReturn(
                        DATABASE_TIME.plusSeconds(3600)
                );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        SLUG,
                        bookingId,
                        RAW_TOKEN,
                        null
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectWhenDatabaseRefusesCancellation() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(1800)
        );

        prepareFutureStart();

        when(bookings.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        SLUG,
                        bookingId,
                        RAW_TOKEN,
                        null
                )
        );

        verifyNoInteractions(history);
    }

    @Test
    void shouldPreserveAuthorizationLockAndHistoryOrder() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(1800)
        );

        prepareFutureStart();

        prepareSuccessfulCancellation(
                BookingStatus.CONFIRMED
        );

        useCase.execute(
                SLUG,
                bookingId,
                RAW_TOKEN,
                null
        );

        var order = inOrder(
                tenantFinder,
                authorization,
                rateLimit,
                bookings,
                policies,
                databaseTime,
                history
        );

        order.verify(tenantFinder).execute(SLUG);

        order.verify(authorization).executeForUpdate(
                tenantId,
                bookingId,
                RAW_TOKEN
        );

        order.verify(rateLimit).enforceCancel(
                tenantId,
                bookingId
        );

        order.verify(bookings).findByIdForUpdate(
                tenantId,
                bookingId
        );

        order.verify(policies)
                .findByTenantId(tenantId);

        order.verify(databaseTime).now();

        order.verify(bookings).cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        );

        order.verify(history).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.customer(customerId),
                null,
                CANCELLED_AT
        );

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldNotConsumeBookingQuotaWhenAuthorizationFails() {

        prepareTenant();

        when(authorization.executeForUpdate(
                tenantId,
                bookingId,
                RAW_TOKEN
        )).thenThrow(
                new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED
                )
        );

        assertUnauthorized();

        verifyNoInteractions(
                rateLimit,
                bookings,
                policies,
                databaseTime,
                history
        );
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private void prepareTenant() {

        when(tenantFinder.execute(SLUG))
                .thenReturn(
                        new FindPublicTenantUseCase.PublicTenant(
                                tenantId,
                                SLUG,
                                "Spa da Lu",
                                null,
                                "#65734B",
                                "#F5F0E6",
                                "America/Sao_Paulo"
                        )
                );
    }

    private void prepareContext(
            Instant credentialExpiresAt
    ) {

        prepareTenant();

        PublicBookingAccessToken credential =
                new PublicBookingAccessToken(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        "a".repeat(64),
                        DATABASE_TIME.minusSeconds(600),
                        credentialExpiresAt,
                        null
                );

        when(authorization.executeForUpdate(
                tenantId,
                bookingId,
                RAW_TOKEN
        )).thenReturn(credential);

        when(bookings.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(booking));

        when(policies.findByTenantId(
                tenantId
        )).thenReturn(Optional.of(policy));

        when(databaseTime.now())
                .thenReturn(DATABASE_TIME);
    }

    private void prepareBooking(
            BookingStatus status,
            Instant credentialExpiresAt
    ) {

        prepareContext(credentialExpiresAt);

        when(booking.status()).thenReturn(status);
    }

    private void prepareFutureStart() {

        when(booking.start()).thenReturn(
                DATABASE_TIME.plus(7, ChronoUnit.DAYS)
        );
    }

    private void prepareSuccessfulCancellation(
            BookingStatus expectedStatus
    ) {

        when(booking.customerId())
                .thenReturn(customerId);

        when(bookings.cancelIfAllowed(
                tenantId,
                bookingId,
                expectedStatus,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.of(CANCELLED_AT));
    }

    private void assertUnauthorized() {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> useCase.execute(
                                SLUG,
                                bookingId,
                                RAW_TOKEN,
                                null
                        )
                );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );
    }

    private void assertNoMutation() {

        verify(bookings, never()).cancelIfAllowed(
                any(),
                any(),
                any(),
                anyInt()
        );

        verifyNoInteractions(history);
    }
}
