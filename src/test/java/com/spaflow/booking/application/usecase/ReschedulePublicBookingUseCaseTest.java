package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingRescheduleIdempotencyRepositoryPort;
import com.spaflow.booking.application.service.BookingRescheduleService;
import com.spaflow.booking.application.service.PublicBookingRescheduleFingerprintService;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReschedulePublicBookingUseCaseTest {

    @Mock
    private FindPublicTenantUseCase tenantFinder;

    @Mock
    private AuthorizePublicBookingAccessUseCase authorization;

    @Mock
    private BookingRepositoryPort bookings;

    @Mock
    private BookingPolicyRepositoryPort policies;

    @Mock
    private BookingRescheduleHistoryRepositoryPort reschedules;

    @Mock
    private BookingRescheduleService rescheduleService;

    @Mock
    private PublicBookingRescheduleIdempotencyRepositoryPort idempotencyRepository;

    @Mock
    private PublicBookingRescheduleFingerprintService fingerprintService;

    @Mock
    private PublicBookingAccessRateLimitService rateLimit;

    @Mock
    private ScheduleLockPort scheduleLock;

    private ReschedulePublicBookingUseCase useCase;

    private static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");

    private final UUID tenantId = UUID.randomUUID();

    private final UUID bookingId = UUID.randomUUID();

    private final UUID idempotencyKey = UUID.randomUUID();

    private final String slug = "spa-test";

    private final String rawToken = "A".repeat(43);

    private final Instant expectedStart = NOW.plusSeconds(7 * 86400L);

    private final Instant requestedStart = expectedStart.plusSeconds(3600);

    private static final long EXPECTED_REVISION = 0L;

    @BeforeEach
    void setUp() {

        Clock clock = Clock.fixed(
                NOW,
                ZoneOffset.UTC
        );

        useCase = new ReschedulePublicBookingUseCase(
                tenantFinder,
                authorization,
                bookings,
                policies,
                reschedules,
                rescheduleService,
                idempotencyRepository,
                fingerprintService,
                clock,
                rateLimit,
                scheduleLock
        );
    }

    // =====================================================
    // VALIDAÇÃO DOS PARÂMETROS
    // =====================================================

    @Test
    void shouldRejectMissingIdempotencyKeyBeforeAnyInteraction() {

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        bookingId,
                        rawToken,
                        null,
                        expectedStart,
                        EXPECTED_REVISION,
                        requestedStart,
                        null
                )
        ).isInstanceOf(NullPointerException.class);

        assertNoExternalInteractions();
    }

    @Test
    void shouldRejectNegativeRevisionBeforeAnyInteraction() {

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        bookingId,
                        rawToken,
                        idempotencyKey,
                        expectedStart,
                        -1L,
                        requestedStart,
                        null
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertNoExternalInteractions();
    }

    @Test
    void shouldRejectOversizedReasonBeforeAnyInteraction() {

        assertThatThrownBy(() ->
                useCase.execute(
                        slug,
                        bookingId,
                        rawToken,
                        idempotencyKey,
                        expectedStart,
                        EXPECTED_REVISION,
                        requestedStart,
                        "A".repeat(501)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertNoExternalInteractions();
    }

    // =====================================================
    // RESOLUÇÃO DO TENANT
    // =====================================================

    @Test
    void shouldNotAcquireScheduleLockWhenTenantIsNotFound() {

        when(tenantFinder.execute(slug))
                .thenThrow(
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND
                        )
                );

        assertHttpStatus(HttpStatus.NOT_FOUND);

        verify(tenantFinder).execute(slug);

        verifyNoInteractions(
                authorization,
                rateLimit,
                scheduleLock,
                bookings
        );

        assertNoBookingProcessing();
    }

    // =====================================================
    // AUTORIZAÇÃO PRELIMINAR
    // =====================================================

    @Test
    void shouldNotAcquireScheduleLockWhenAuthorizationFails() {

        mockTenant();

        when(authorization.execute(
                tenantId,
                bookingId,
                rawToken
        )).thenThrow(unauthorized());

        assertHttpStatus(HttpStatus.UNAUTHORIZED);

        var order = inOrder(
                tenantFinder,
                authorization
        );

        order.verify(tenantFinder).execute(slug);

        order.verify(authorization).execute(
                tenantId,
                bookingId,
                rawToken
        );

        verifyNoMoreInteractions(authorization);

        verifyNoInteractions(
                rateLimit,
                scheduleLock,
                bookings
        );

        assertNoBookingProcessing();
    }

    // =====================================================
    // RATE LIMIT
    // =====================================================

    @ParameterizedTest
    @EnumSource(
            value = HttpStatus.class,
            names = {
                    "TOO_MANY_REQUESTS",
                    "SERVICE_UNAVAILABLE"
            }
    )
    void shouldNotAcquireScheduleLockWhenRateLimitFails(
            HttpStatus status
    ) {

        mockPreliminaryAuthorization();

        doThrow(
                new ResponseStatusException(status)
        ).when(rateLimit).enforceReschedule(
                tenantId,
                bookingId
        );

        assertHttpStatus(status);

        var order = inOrder(
                tenantFinder,
                authorization,
                rateLimit
        );

        order.verify(tenantFinder).execute(slug);

        order.verify(authorization).execute(
                tenantId,
                bookingId,
                rawToken
        );

        order.verify(rateLimit).enforceReschedule(
                tenantId,
                bookingId
        );

        verifyNoMoreInteractions(authorization);

        verifyNoInteractions(
                scheduleLock,
                bookings
        );

        assertNoBookingProcessing();
    }

    // =====================================================
    // ADVISORY LOCK
    // =====================================================

    @Test
    void shouldStopWhenScheduleLockAcquisitionFails() {

        mockPreliminaryAuthorization();

        doThrow(
                new IllegalTransactionStateException(
                        "Não foi possível adquirir o lock da agenda."
                )
        ).when(scheduleLock).acquire(tenantId);

        assertThatThrownBy(this::execute)
                .isInstanceOf(
                        IllegalTransactionStateException.class
                );

        var order = inOrder(
                tenantFinder,
                authorization,
                rateLimit,
                scheduleLock
        );

        order.verify(tenantFinder).execute(slug);

        order.verify(authorization).execute(
                tenantId,
                bookingId,
                rawToken
        );

        order.verify(rateLimit).enforceReschedule(
                tenantId,
                bookingId
        );

        order.verify(scheduleLock).acquire(tenantId);

        verifyNoMoreInteractions(authorization);

        verifyNoInteractions(bookings);

        assertNoBookingProcessing();
    }

    // =====================================================
    // REVALIDAÇÃO DA CREDENCIAL
    // =====================================================

    @Test
    void shouldRejectCredentialInvalidatedBeforeLockedAuthorization() {

        mockPreliminaryAuthorization();

        when(authorization.executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        )).thenThrow(unauthorized());

        assertHttpStatus(HttpStatus.UNAUTHORIZED);

        verifyAuthorizationAndLockOrder();

        verifyNoInteractions(bookings);

        assertNoBookingProcessing();
    }

    @Test
    void shouldRejectCredentialExpiredWhileWaitingForBookingLock() {

        mockPreliminaryAuthorization();

        PublicBookingAccessToken expiredCredential =
                new PublicBookingAccessToken(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        "a".repeat(64),
                        NOW.minusSeconds(3600),
                        NOW,
                        null
                );

        when(authorization.executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        )).thenReturn(expiredCredential);

        Booking current = mock(Booking.class);

        when(bookings.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(current));

        assertHttpStatus(HttpStatus.UNAUTHORIZED);

        verifyCompleteLockOrder();

        verifyNoInteractions(current);

        assertNoBookingProcessing();
    }

    // =====================================================
    // ORDENAÇÃO DOS LOCKS
    // =====================================================

    @Test
    void shouldAcquireLocksInExpectedOrderBeforeReadingBooking() {

        mockPreliminaryAuthorization();

        when(authorization.executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        )).thenReturn(validCredential());

        when(bookings.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThatThrownBy(this::execute)
                .isInstanceOf(
                        BookingNotFoundException.class
                );

        verifyCompleteLockOrder();

        assertNoBookingProcessing();
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private ReschedulePublicBookingUseCase.Result execute() {

        return useCase.execute(
                slug,
                bookingId,
                rawToken,
                idempotencyKey,
                expectedStart,
                EXPECTED_REVISION,
                requestedStart,
                "Teste de segurança transacional"
        );
    }

    private void mockTenant() {

        when(tenantFinder.execute(slug))
                .thenReturn(
                        new FindPublicTenantUseCase.PublicTenant(
                                tenantId,
                                slug,
                                "Spa Test",
                                null,
                                "#65734B",
                                "#F5F0E6",
                                "America/Sao_Paulo"
                        )
                );
    }

    private void mockPreliminaryAuthorization() {

        mockTenant();

        when(authorization.execute(
                tenantId,
                bookingId,
                rawToken
        )).thenReturn(validCredential());
    }

    private PublicBookingAccessToken validCredential() {

        return new PublicBookingAccessToken(
                UUID.randomUUID(),
                tenantId,
                bookingId,
                "a".repeat(64),
                NOW.minusSeconds(60),
                NOW.plusSeconds(3600),
                null
        );
    }

    private ResponseStatusException unauthorized() {

        return new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Credencial de agendamento inválida ou expirada."
        );
    }

    private void assertHttpStatus(HttpStatus expectedStatus) {

        assertThatThrownBy(this::execute)
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> org.assertj.core.api.Assertions
                                .assertThat(exception.getStatusCode())
                                .isEqualTo(expectedStatus)
                );
    }

    private void verifyAuthorizationAndLockOrder() {

        var order = inOrder(
                tenantFinder,
                authorization,
                rateLimit,
                scheduleLock
        );

        order.verify(tenantFinder).execute(slug);

        order.verify(authorization).execute(
                tenantId,
                bookingId,
                rawToken
        );

        order.verify(rateLimit).enforceReschedule(
                tenantId,
                bookingId
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(authorization).executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        );

        verifyNoMoreInteractions(
                tenantFinder,
                authorization,
                rateLimit,
                scheduleLock
        );
    }

    private void verifyCompleteLockOrder() {

        var order = inOrder(
                tenantFinder,
                authorization,
                rateLimit,
                scheduleLock,
                bookings
        );

        order.verify(tenantFinder).execute(slug);

        order.verify(authorization).execute(
                tenantId,
                bookingId,
                rawToken
        );

        order.verify(rateLimit).enforceReschedule(
                tenantId,
                bookingId
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(authorization).executeForUpdate(
                tenantId,
                bookingId,
                rawToken
        );

        order.verify(bookings).findByIdForUpdate(
                tenantId,
                bookingId
        );

        verifyNoMoreInteractions(
                tenantFinder,
                authorization,
                rateLimit,
                scheduleLock,
                bookings
        );
    }

    private void assertNoBookingProcessing() {

        verifyNoInteractions(
                policies,
                reschedules,
                rescheduleService,
                idempotencyRepository,
                fingerprintService
        );
    }

    private void assertNoExternalInteractions() {

        verifyNoInteractions(
                tenantFinder,
                authorization,
                rateLimit,
                scheduleLock,
                bookings
        );

        assertNoBookingProcessing();
    }
}
