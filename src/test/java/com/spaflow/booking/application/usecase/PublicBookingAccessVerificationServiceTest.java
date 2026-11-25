package com.spaflow.booking.application.usecase;

import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PublicBookingAccessVerificationServiceTest {

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private FindPublicTenantUseCase tenantFinder;

    @Mock
    private PublicBookingAccessRateLimitService rateLimit;

    @Mock
    private MatchPublicBookingVerifiedContactUseCase matchContact;

    @Mock
    private PublicBookingAccessVerificationTransactionalService
            transactionalService;

    @InjectMocks
    private PublicBookingAccessVerificationService service;

    private final UUID tenantId = UUID.randomUUID();

    private final UUID bookingId = UUID.randomUUID();

    private final UUID verificationId = UUID.randomUUID();

    private static final String SLUG = "spa-teste";

    private static final String EMAIL = "cliente@example.test";

    @BeforeEach
    void setUp() {

        when(tenantFinder.execute(SLUG).id())
                .thenReturn(tenantId);
    }

    @Test
    void shouldNormalizeContactAndEnforceLimitsBeforeStart() {

        var expected =
                new PublicBookingAccessVerificationTransactionalService
                        .StartResult(
                        verificationId,
                        Instant.now().plusSeconds(300)
                );

        when(transactionalService.start(
                tenantId,
                bookingId,
                EMAIL
        )).thenReturn(expected);

        var result = service.start(
                SLUG,
                bookingId,
                " CLIENTE@EXAMPLE.TEST "
        );

        assertThat(result).isEqualTo(expected);

        var order = inOrder(
                rateLimit,
                transactionalService
        );

        order.verify(rateLimit)
                .enforceStart(tenantId, bookingId);

        order.verify(rateLimit)
                .enforceSend(
                        tenantId,
                        VerificationChannel.EMAIL,
                        EMAIL
                );

        order.verify(transactionalService)
                .start(
                        tenantId,
                        bookingId,
                        EMAIL
                );
    }

    @Test
    void shouldNotStartWhenBookingRateLimitIsExceeded() {

        doThrow(new RateLimitExceededException(
                Duration.ofSeconds(60)
        )).when(rateLimit)
                .enforceStart(tenantId, bookingId);

        assertThatThrownBy(() ->
                service.start(
                        SLUG,
                        bookingId,
                        EMAIL
                )
        ).isInstanceOf(RateLimitExceededException.class);

        verifyNoInteractions(transactionalService);

        verify(rateLimit, never())
                .enforceSend(any(), any(), any());
    }

    @Test
    void shouldNotStartWhenDestinationRateLimitIsExceeded() {

        doThrow(new RateLimitExceededException(
                Duration.ofSeconds(60)
        )).when(rateLimit)
                .enforceSend(
                        tenantId,
                        VerificationChannel.EMAIL,
                        EMAIL
                );

        assertThatThrownBy(() ->
                service.start(
                        SLUG,
                        bookingId,
                        EMAIL
                )
        ).isInstanceOf(RateLimitExceededException.class);

        verifyNoInteractions(transactionalService);
    }

    @Test
    void shouldEnforceChallengeLimitBeforeVerification() {

        var expected =
                PublicBookingAccessVerificationTransactionalService
                        .VerifyResult.invalid();

        when(transactionalService.verify(
                tenantId,
                bookingId,
                verificationId,
                "123456"
        )).thenReturn(expected);

        var result = service.verify(
                SLUG,
                bookingId,
                verificationId,
                "123456"
        );

        assertThat(result).isEqualTo(expected);

        var order = inOrder(
                rateLimit,
                transactionalService
        );

        order.verify(rateLimit)
                .enforceVerify(
                        tenantId,
                        bookingId,
                        verificationId
                );

        order.verify(transactionalService)
                .verify(
                        tenantId,
                        bookingId,
                        verificationId,
                        "123456"
                );
    }

    @Test
    void shouldNotVerifyWhenChallengeLimitIsExceeded() {

        doThrow(new RateLimitExceededException(
                Duration.ofSeconds(60)
        )).when(rateLimit)
                .enforceVerify(
                        tenantId,
                        bookingId,
                        verificationId
                );

        assertThatThrownBy(() ->
                service.verify(
                        SLUG,
                        bookingId,
                        verificationId,
                        "123456"
                )
        ).isInstanceOf(RateLimitExceededException.class);

        verifyNoInteractions(transactionalService);
    }

    @Test
    void shouldNotResendWhenContactDoesNotMatch() {

        when(matchContact.execute(
                tenantId,
                bookingId,
                EMAIL
        )).thenReturn(Optional.empty());

        service.resend(
                SLUG,
                bookingId,
                verificationId,
                EMAIL
        );

        var order = inOrder(rateLimit, matchContact);

        order.verify(rateLimit)
                .enforceResend(
                        tenantId,
                        bookingId,
                        verificationId
                );

        order.verify(rateLimit)
                .enforceSend(
                        tenantId,
                        VerificationChannel.EMAIL,
                        EMAIL
                );

        order.verify(matchContact)
                .execute(
                        tenantId,
                        bookingId,
                        EMAIL
                );

        verifyNoInteractions(transactionalService);
    }

    @Test
    void shouldNotResendWhenChallengeLimitIsExceeded() {

        doThrow(new RateLimitExceededException(
                Duration.ofSeconds(60)
        )).when(rateLimit)
                .enforceResend(
                        tenantId,
                        bookingId,
                        verificationId
                );

        assertThatThrownBy(() ->
                service.resend(
                        SLUG,
                        bookingId,
                        verificationId,
                        EMAIL
                )
        ).isInstanceOf(RateLimitExceededException.class);

        verifyNoInteractions(
                matchContact,
                transactionalService
        );
    }
}
