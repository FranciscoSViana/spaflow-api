package com.spaflow.tenant.application.usecase;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.tenant.application.port.out.TenantRegistrationOutboxPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class TenantRegistrationOutboxWorker {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    TenantRegistrationOutboxWorker.class
            );

    private static final int BATCH_SIZE = 20;

    private final TenantRegistrationOutboxPort outbox;

    private final NotificationPayloadCryptoPort crypto;

    private final CustomerIdentityEmailSenderPort sender;

    public TenantRegistrationOutboxWorker(
            TenantRegistrationOutboxPort outbox,
            NotificationPayloadCryptoPort crypto,
            CustomerIdentityEmailSenderPort sender
    ) {

        this.outbox = outbox;

        this.crypto = crypto;

        this.sender = sender;
    }

    public int processBatch() {

        outbox.cleanupUnavailable();

        int processed = 0;

        for (int index = 0;
             index < BATCH_SIZE;
             index++) {

            var candidate = outbox.claim();

            if (candidate.isEmpty()) {

                break;
            }

            process(
                    candidate.orElseThrow()
            );

            processed++;
        }

        return processed;
    }

    private void process(
            TenantRegistrationOutboxPort
                    .ClaimedMessage candidate
    ) {

        if (!outbox.isDeliverable(
                candidate.id(),
                candidate.leaseId()
        )) {

            outbox.cancel(
                    candidate.id(),
                    candidate.leaseId()
            );

            return;
        }

        try {

            var message =
                    crypto.decrypt(
                            candidate.registrationId(),
                            candidate.id(),
                            candidate.payload()
                    );

            if (message.channel()
                    != NotificationChannel.EMAIL) {

                outbox.cancel(
                        candidate.id(),
                        candidate.leaseId()
                );

                return;
            }

            if (!outbox.isDeliverable(
                    candidate.id(),
                    candidate.leaseId()
            )) {

                outbox.cancel(
                        candidate.id(),
                        candidate.leaseId()
                );

                return;
            }

            sender.send(
                    message.destination(),
                    message.subject(),
                    message.body()
            );

        } catch (RuntimeException exception) {

            int delaySeconds =
                    Math.min(
                            300,
                            15 * (
                                    1 << (
                                            candidate.attempts() - 1
                                    )
                            )
                    );

            outbox.markFailure(
                    candidate.id(),
                    candidate.leaseId(),
                    delaySeconds
            );

            LOGGER.warn(
                    "Registration notification failed: "
                            + "id={}, attempt={}",
                    candidate.id(),
                    candidate.attempts()
            );

            return;
        }

        boolean marked =
                outbox.markSent(
                        candidate.id(),
                        candidate.leaseId()
                );

        if (!marked) {

            LOGGER.warn(
                    "Registration notification lease lost: id={}",
                    candidate.id()
            );
        }
    }
}
