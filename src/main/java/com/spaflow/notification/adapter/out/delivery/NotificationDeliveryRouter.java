package com.spaflow.notification.adapter.out.delivery;

import com.spaflow.notification.application.port.out.NotificationChannelSender;
import com.spaflow.notification.application.port.out.NotificationDeliveryException;
import com.spaflow.notification.application.port.out.NotificationDeliveryPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class NotificationDeliveryRouter
        implements NotificationDeliveryPort {

    private final Map<
            NotificationChannel,
            NotificationChannelSender
            > senders;

    public NotificationDeliveryRouter(
            List<NotificationChannelSender> providers
    ) {

        Map<NotificationChannel, NotificationChannelSender> registry =
                new EnumMap<>(NotificationChannel.class);

        for (NotificationChannelSender provider : providers) {

            NotificationChannel channel =
                    Objects.requireNonNull(provider.channel());

            NotificationChannelSender previous =
                    registry.putIfAbsent(
                            channel,
                            provider
                    );

            if (previous != null) {

                throw new IllegalStateException(
                        "Duplicate notification provider for channel: "
                                + channel
                );
            }
        }

        this.senders = Map.copyOf(registry);
    }

    @Override
    public void send(
            UUID tenantId,
            UUID notificationId,
            NotificationMessage message
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);
        Objects.requireNonNull(message);

        NotificationChannelSender sender =
                senders.get(message.channel());

        if (sender == null) {

            throw NotificationDeliveryException.retryableFailure(
                    "NOTIFICATION_CHANNEL_UNAVAILABLE"
            );
        }

        sender.send(
                tenantId,
                notificationId,
                message
        );
    }
}
