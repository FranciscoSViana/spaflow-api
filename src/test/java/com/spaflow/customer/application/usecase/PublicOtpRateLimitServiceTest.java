package com.spaflow.customer.application.usecase;

import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PublicOtpRateLimitServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID VERIFICATION_ID =
            UUID.randomUUID();

    private static final String EMAIL =
            "cliente@example.com";

    private static final String PHONE =
            "+5511999999999";

    private RateLimitService rateLimitService;

    private PublicOtpRateLimitService service;

    @BeforeEach
    void setUp() {

        rateLimitService = mock(RateLimitService.class);

        service = new PublicOtpRateLimitService(
                rateLimitService
        );
    }

    @Test
    void shouldEnforceTenantAndGlobalEmailLimits() {

        service.enforceSend(
                TENANT_ID,
                VerificationChannel.EMAIL,
                EMAIL
        );

        var order = inOrder(rateLimitService);

        order.verify(rateLimitService).enforce(
                "OTP_SEND_TENANT_DESTINATION",
                TENANT_ID + ":EMAIL:" + EMAIL
        );

        order.verify(rateLimitService).enforce(
                "OTP_SEND_GLOBAL_DESTINATION",
                "EMAIL:" + EMAIL
        );
    }

    @Test
    void shouldEnforceTenantAndGlobalSmsLimits() {

        service.enforceSend(
                TENANT_ID,
                VerificationChannel.SMS,
                PHONE
        );

        verify(rateLimitService).enforce(
                "OTP_SEND_TENANT_DESTINATION",
                TENANT_ID + ":SMS:" + PHONE
        );

        verify(rateLimitService).enforce(
                "OTP_SEND_GLOBAL_DESTINATION",
                "SMS:" + PHONE
        );
    }

    @Test
    void shouldEnforceVerificationChallengeLimit() {

        service.enforceVerify(
                TENANT_ID,
                VERIFICATION_ID
        );

        verify(rateLimitService).enforce(
                "OTP_VERIFY_CHALLENGE",
                TENANT_ID + ":" + VERIFICATION_ID
        );
    }

    @Test
    void shouldEnforceResendChallengeLimit() {

        service.enforceResend(
                TENANT_ID,
                VERIFICATION_ID
        );

        verify(rateLimitService).enforce(
                "OTP_RESEND_CHALLENGE",
                TENANT_ID + ":" + VERIFICATION_ID
        );
    }

    @Test
    void shouldStopWhenTenantLimitIsExceeded() {

        doThrow(
                new RateLimitExceededException(
                        Duration.ofSeconds(60)
                )
        ).when(rateLimitService).enforce(
                "OTP_SEND_TENANT_DESTINATION",
                TENANT_ID + ":EMAIL:" + EMAIL
        );

        assertThatThrownBy(() ->
                service.enforceSend(
                        TENANT_ID,
                        VerificationChannel.EMAIL,
                        EMAIL
                )
        ).isInstanceOf(
                RateLimitExceededException.class
        );

        verify(rateLimitService, never()).enforce(
                eq("OTP_SEND_GLOBAL_DESTINATION"),
                anyString()
        );
    }

    @Test
    void shouldRejectWhenGlobalLimitIsExceeded() {

        doThrow(
                new RateLimitExceededException(
                        Duration.ofSeconds(120)
                )
        ).when(rateLimitService).enforce(
                "OTP_SEND_GLOBAL_DESTINATION",
                "EMAIL:" + EMAIL
        );

        assertThatThrownBy(() ->
                service.enforceSend(
                        TENANT_ID,
                        VerificationChannel.EMAIL,
                        EMAIL
                )
        ).isInstanceOf(
                RateLimitExceededException.class
        );
    }
}
