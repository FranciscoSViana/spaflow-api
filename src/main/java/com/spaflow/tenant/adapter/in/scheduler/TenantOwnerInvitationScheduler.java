package com.spaflow.tenant.adapter.in.scheduler;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.tenant.application.port.out.TenantRegistrationManagementRepositoryPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("prod | production")
@ConditionalOnProperty(
        prefix = "spaflow.tenant.registration",
        name = "invitation-scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class TenantOwnerInvitationScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(
                    TenantOwnerInvitationScheduler.class
            );

    private static final int MAX_BATCH_SIZE = 10;

    private final TenantRegistrationManagementRepositoryPort repository;
    private final NotificationPayloadCryptoPort crypto;
    private final CustomerIdentityEmailSenderPort sender;

    public TenantOwnerInvitationScheduler(
            TenantRegistrationManagementRepositoryPort repository,
            NotificationPayloadCryptoPort crypto,
            CustomerIdentityEmailSenderPort sender
    ) {

        this.repository = repository;
        this.crypto = crypto;
        this.sender = sender;
    }

    @Scheduled(fixedDelay = 5000)
    public void process() {

        repository.cleanupDeliveries();

        for (int index = 0; index < MAX_BATCH_SIZE; index++) {

            var claimed = repository.claimDelivery(
                    UUID.randomUUID()
            );

            if (claimed.isEmpty()) {
                return;
            }

            var delivery = claimed.get();

            boolean successful = false;

            try {

                var message = crypto.decrypt(
                        delivery.registrationId(),
                        delivery.messageId(),
                        delivery.payload()
                );

                sender.send(
                        message.destination(),
                        message.subject(),
                        message.body()
                );

                successful = true;

            } catch (Exception exception) {

                log.warn(
                        "Falha no envio do convite. registrationId={} type={}",
                        delivery.registrationId(),
                        exception.getClass().getSimpleName()
                );
            }

            repository.finishDelivery(
                    delivery.registrationId(),
                    delivery.leaseId(),
                    successful
            );
        }
    }
}
