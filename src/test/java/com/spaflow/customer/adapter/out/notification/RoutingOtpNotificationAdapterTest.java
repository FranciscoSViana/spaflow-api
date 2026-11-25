package com.spaflow.customer.adapter.out.notification;

import com.spaflow.customer.application.port.out.EmailOtpSender;
import com.spaflow.customer.application.port.out.NotificationProviderException;
import com.spaflow.customer.application.port.out.SmsOtpSender;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RoutingOtpNotificationAdapterTest {

    private EmailOtpSender emailSender;
    private SmsOtpSender smsSender;

    private RoutingOtpNotificationAdapter adapter;

    @BeforeEach
    void setUp() {

        emailSender = mock(EmailOtpSender.class);
        smsSender = mock(SmsOtpSender.class);

        adapter = new RoutingOtpNotificationAdapter(
                emailSender,
                smsSender
        );
    }

    @Test
    void shouldRouteEmailNotification() {

        adapter.send(
                VerificationChannel.EMAIL,
                "cliente@example.com",
                "123456"
        );

        verify(emailSender).send(
                "cliente@example.com",
                "123456"
        );

        verifyNoInteractions(smsSender);
    }

    @Test
    void shouldRouteSmsNotification() {

        adapter.send(
                VerificationChannel.SMS,
                "+5511999999999",
                "123456"
        );

        verify(smsSender).send(
                "+5511999999999",
                "123456"
        );

        verifyNoInteractions(emailSender);
    }

    @Test
    void shouldPropagateProviderFailure() {

        var failure =
                NotificationProviderException.transientFailure(
                        "PROVIDER_TIMEOUT"
                );

        doThrow(failure)
                .when(emailSender)
                .send("cliente@example.com", "123456");

        assertThatThrownBy(
                () -> adapter.sendEmail(
                        "cliente@example.com",
                        "123456"
                )
        ).isSameAs(failure);

        verifyNoInteractions(smsSender);
    }
}
