package com.spaflow.shared.application.usecase;

import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.shared.application.exception.RateLimitUnavailableException;
import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import com.spaflow.shared.config.RateLimitProperties;
import com.spaflow.shared.domain.ratelimit.RateLimitDecision;
import com.spaflow.shared.domain.ratelimit.RateLimitPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class RateLimitServiceTest {

    private static final String POLICY = "OTP_START_IP";

    private static final String SUBJECT = "192.0.2.10";

    private RateLimitRepositoryPort repository;

    private RateLimitService service;

    @BeforeEach
    void setUp() {

        repository = mock(RateLimitRepositoryPort.class);

        var policies =
                new HashMap<String, RateLimitProperties.Rule>();

        for (String name : new String[]{

                // OTP para criação de agendamento
                "OTP_START_IP",
                "OTP_VERIFY_IP",
                "OTP_RESEND_IP",
                "OTP_SEND_TENANT_DESTINATION",
                "OTP_SEND_GLOBAL_DESTINATION",
                "OTP_VERIFY_CHALLENGE",
                "OTP_RESEND_CHALLENGE",

                // Criação pública de agendamento
                "PUBLIC_BOOKING_CREATE_IP",

                // Recuperação e consulta de agendamento
                "BOOKING_ACCESS_READ_IP",
                "BOOKING_ACCESS_READ_BOOKING",
                "BOOKING_ACCESS_START_IP",
                "BOOKING_ACCESS_VERIFY_IP",
                "BOOKING_ACCESS_RESEND_IP",
                "BOOKING_ACCESS_START_BOOKING",
                "BOOKING_ACCESS_VERIFY_CHALLENGE",
                "BOOKING_ACCESS_RESEND_CHALLENGE",
                "BOOKING_ACCESS_SEND_TENANT_DESTINATION"

        }) {

            policies.put(
                    name,
                    new RateLimitProperties.Rule(
                            3,
                            Duration.ofMinutes(10)
                    )
            );
        }

        // Cancelamento público por IP
        policies.put(
                "BOOKING_ACCESS_CANCEL_IP",
                new RateLimitProperties.Rule(
                        10,
                        Duration.ofMinutes(10)
                )
        );

        // Cancelamento público por agendamento
        policies.put(
                "BOOKING_ACCESS_CANCEL_BOOKING",
                new RateLimitProperties.Rule(
                        5,
                        Duration.ofMinutes(15)
                )
        );

        // Reagendamento público por IP
        policies.put(
                "BOOKING_ACCESS_RESCHEDULE_IP",
                new RateLimitProperties.Rule(
                        10,
                        Duration.ofMinutes(10)
                )
        );

        // Reagendamento público por agendamento
        policies.put(
                "BOOKING_ACCESS_RESCHEDULE_BOOKING",
                new RateLimitProperties.Rule(
                        5,
                        Duration.ofMinutes(15)
                )
        );

        var properties = new RateLimitProperties(
                Base64.getEncoder()
                        .encodeToString(new byte[32]),
                policies
        );

        service = new RateLimitService(
                repository,
                properties
        );
    }

    // CT01
    @Test
    void shouldAllowRequestWithinLimit() {

        when(repository.consume(any(), anyString()))
                .thenReturn(
                        RateLimitDecision.allowed(2)
                );

        assertThatCode(() ->
                service.enforce(POLICY, SUBJECT)
        ).doesNotThrowAnyException();

        verify(repository).consume(
                any(RateLimitPolicy.class),
                anyString()
        );
    }

    // CT02
    @Test
    void shouldRejectRequestWhenLimitIsExceeded() {

        when(repository.consume(any(), anyString()))
                .thenReturn(
                        RateLimitDecision.denied(
                                Duration.ofSeconds(120)
                        )
                );

        var exception = catchThrowableOfType(
                () -> service.enforce(POLICY, SUBJECT),
                RateLimitExceededException.class
        );

        assertThat(exception.getRetryAfter())
                .isEqualTo(Duration.ofSeconds(120));
    }

    // CT03
    @Test
    void shouldNeverPersistRawSubject() {

        when(repository.consume(any(), anyString()))
                .thenReturn(
                        RateLimitDecision.allowed(2)
                );

        service.enforce(POLICY, SUBJECT);

        var captor = ArgumentCaptor.forClass(String.class);

        verify(repository).consume(
                any(),
                captor.capture()
        );

        assertThat(captor.getValue())
                .matches("[a-f0-9]{64}")
                .doesNotContain(SUBJECT);
    }

    // CT04
    @Test
    void shouldGenerateStableHashForSameSubject() {

        when(repository.consume(any(), anyString()))
                .thenReturn(
                        RateLimitDecision.allowed(2)
                );

        service.enforce(POLICY, SUBJECT);
        service.enforce(POLICY, SUBJECT);

        var captor = ArgumentCaptor.forClass(String.class);

        verify(repository, times(2)).consume(
                any(),
                captor.capture()
        );

        assertThat(captor.getAllValues().get(0))
                .isEqualTo(
                        captor.getAllValues().get(1)
                );
    }

    // CT05
    @Test
    void shouldSeparateHashesBetweenPolicies() {

        when(repository.consume(any(), anyString()))
                .thenReturn(
                        RateLimitDecision.allowed(2)
                );

        service.enforce("OTP_START_IP", SUBJECT);
        service.enforce("OTP_VERIFY_IP", SUBJECT);

        var captor = ArgumentCaptor.forClass(String.class);

        verify(repository, times(2)).consume(
                any(),
                captor.capture()
        );

        assertThat(captor.getAllValues())
                .doesNotHaveDuplicates();
    }

    // CT06
    @Test
    void shouldFailClosedWhenDatabaseIsUnavailable() {

        when(repository.consume(any(), anyString()))
                .thenThrow(
                        new DataAccessResourceFailureException(
                                "Simulated database failure"
                        )
                );

        assertThatThrownBy(() ->
                service.enforce(POLICY, SUBJECT)
        ).isInstanceOf(
                RateLimitUnavailableException.class
        );
    }

    // CT07
    @Test
    void shouldRejectUnknownPolicy() {

        assertThatThrownBy(() ->
                service.enforce(
                        "UNKNOWN_POLICY",
                        SUBJECT
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );

        verifyNoInteractions(repository);
    }

    // CT08
    @Test
    void shouldRejectEmptySubject() {

        assertThatThrownBy(() ->
                service.enforce(POLICY, "")
        ).isInstanceOf(
                IllegalArgumentException.class
        );

        verifyNoInteractions(repository);
    }
}
