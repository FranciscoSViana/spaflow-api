package com.spaflow.booking.application.usecase;

import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.Mockito.*;

class PublicBookingAccessRateLimitServiceTest {

    private RateLimitService rateLimit;

    private PublicBookingAccessRateLimitService service;

    private final UUID tenantId = UUID.randomUUID();

    private final UUID bookingId = UUID.randomUUID();

    private final UUID verificationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {

        rateLimit = mock(RateLimitService.class);

        service = new PublicBookingAccessRateLimitService(
                rateLimit
        );
    }

    @Test
    void shouldEnforceBookingStartLimit() {

        service.enforceStart(
                tenantId,
                bookingId
        );

        verify(rateLimit).enforce(
                "BOOKING_ACCESS_START_BOOKING",
                tenantId + ":" + bookingId
        );

        verifyNoMoreInteractions(rateLimit);
    }

    @Test
    void shouldEnforceVerificationChallengeLimit() {

        service.enforceVerify(
                tenantId,
                bookingId,
                verificationId
        );

        verify(rateLimit).enforce(
                "BOOKING_ACCESS_VERIFY_CHALLENGE",
                challengeSubject()
        );

        verifyNoMoreInteractions(rateLimit);
    }

    @Test
    void shouldEnforceResendChallengeLimit() {

        service.enforceResend(
                tenantId,
                bookingId,
                verificationId
        );

        verify(rateLimit).enforce(
                "BOOKING_ACCESS_RESEND_CHALLENGE",
                challengeSubject()
        );

        verifyNoMoreInteractions(rateLimit);
    }

    @Test
    void shouldShareEmailDestinationLimits() {

        String destination = "cliente@example.com";

        service.enforceSend(
                tenantId,
                VerificationChannel.EMAIL,
                destination
        );

        assertDestinationLimits(
                "EMAIL:" + destination
        );
    }

    @Test
    void shouldShareSmsDestinationLimits() {

        String destination = "+5511999990000";

        service.enforceSend(
                tenantId,
                VerificationChannel.SMS,
                destination
        );

        assertDestinationLimits(
                "SMS:" + destination
        );
    }

    @Test
    void shouldEnforceReadLimitByTenantAndBooking() {

        UUID tenantId = UUID.randomUUID();

        UUID bookingId = UUID.randomUUID();

        service.enforceRead(
                tenantId,
                bookingId
        );

        verify(rateLimit).enforce(
                "BOOKING_ACCESS_READ_BOOKING",
                tenantId + ":" + bookingId
        );

        verifyNoMoreInteractions(rateLimit);
    }

    private void assertDestinationLimits(
            String globalSubject
    ) {

        String tenantSubject =
                tenantId + ":" + globalSubject;

        var order = inOrder(rateLimit);

        order.verify(rateLimit).enforce(
                "BOOKING_ACCESS_SEND_TENANT_DESTINATION",
                tenantSubject
        );

        order.verify(rateLimit).enforce(
                "OTP_SEND_TENANT_DESTINATION",
                tenantSubject
        );

        order.verify(rateLimit).enforce(
                "OTP_SEND_GLOBAL_DESTINATION",
                globalSubject
        );

        order.verifyNoMoreInteractions();
    }

    private String challengeSubject() {

        return tenantId + ":" +
                bookingId + ":" +
                verificationId;
    }
}
