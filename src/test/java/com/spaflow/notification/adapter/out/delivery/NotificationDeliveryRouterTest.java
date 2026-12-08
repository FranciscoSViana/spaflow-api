package com.spaflow.notification.adapter.out.delivery;

import com.spaflow.notification.application.port.out.NotificationChannelSender;
import com.spaflow.notification.application.port.out.NotificationDeliveryException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationDeliveryRouterTest {

    private final UUID tenantId =
            UUID.randomUUID();

    private final UUID notificationId =
            UUID.randomUUID();

    private NotificationChannelSender email;

    private NotificationChannelSender sms;

    private NotificationDeliveryRouter router;

    @BeforeEach
    void setUp() {

        email = mock(NotificationChannelSender.class);

        sms = mock(NotificationChannelSender.class);

        when(email.channel())
                .thenReturn(NotificationChannel.EMAIL);

        when(sms.channel())
                .thenReturn(NotificationChannel.SMS);

        router = new NotificationDeliveryRouter(
                List.of(email, sms)
        );
    }

    @Test
    void shouldRouteEmailNotification() {

        NotificationMessage message =
                emailMessage();

        router.send(
                tenantId,
                notificationId,
                message
        );

        verify(email).send(
                tenantId,
                notificationId,
                message
        );

        verify(sms, never())
                .send(any(), any(), any());
    }

    @Test
    void shouldRouteSmsNotification() {

        NotificationMessage message =
                smsMessage();

        router.send(
                tenantId,
                notificationId,
                message
        );

        verify(sms).send(
                tenantId,
                notificationId,
                message
        );

        verify(email, never())
                .send(any(), any(), any());
    }

    @Test
    void shouldRejectDuplicateChannelProviders() {

        NotificationChannelSender duplicate =
                mock(NotificationChannelSender.class);

        when(duplicate.channel())
                .thenReturn(NotificationChannel.EMAIL);

        assertThrows(
                IllegalStateException.class,
                () -> new NotificationDeliveryRouter(
                        List.of(email, duplicate)
                )
        );
    }

    @Test
    void shouldRetryUnavailableChannel() {

        NotificationDeliveryRouter emptyRouter =
                new NotificationDeliveryRouter(
                        List.of()
                );

        NotificationDeliveryException exception =
                assertThrows(
                        NotificationDeliveryException.class,
                        () -> emptyRouter.send(
                                tenantId,
                                notificationId,
                                emailMessage()
                        )
                );

        assertTrue(exception.isRetryable());

        assertEquals(
                "NOTIFICATION_CHANNEL_UNAVAILABLE",
                exception.errorCode()
        );
    }

    @Test
    void shouldPropagateProviderFailure() {

        NotificationDeliveryException failure =
                NotificationDeliveryException
                        .permanentFailure(
                                "EMAIL_INVALID_DESTINATION"
                        );

        NotificationMessage message =
                emailMessage();

        doThrow(failure)
                .when(email)
                .send(
                        tenantId,
                        notificationId,
                        message
                );

        NotificationDeliveryException result =
                assertThrows(
                        NotificationDeliveryException.class,
                        () -> router.send(
                                tenantId,
                                notificationId,
                                message
                        )
                );

        assertSame(failure, result);
    }

    @Test
    void shouldRejectMissingTenant() {

        assertThrows(
                NullPointerException.class,
                () -> router.send(
                        null,
                        notificationId,
                        emailMessage()
                )
        );
    }

    private NotificationMessage emailMessage() {

        return new NotificationMessage(
                NotificationChannel.EMAIL,
                "cliente@example.com",
                "Confirmação",
                "Agendamento confirmado."
        );
    }

    private NotificationMessage smsMessage() {

        return new NotificationMessage(
                NotificationChannel.SMS,
                "+5511999999999",
                null,
                "Agendamento confirmado."
        );
    }
}
