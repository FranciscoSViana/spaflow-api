package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import com.spaflow.identity.application.port.out.CustomerIdentityOutboxRepositoryPort;
import com.spaflow.identity.domain.model.CustomerIdentityOutboxMessage;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Service
public class CustomerIdentityOutboxWorker {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    CustomerIdentityOutboxWorker.class
            );

    private static final Duration LEASE =
            Duration.ofMinutes(2);

    private static final int BATCH_SIZE = 20;

    private final CustomerIdentityOutboxRepositoryPort outbox;

    private final NotificationPayloadCryptoPort crypto;

    private final CustomerIdentityEmailSenderPort sender;

    private final Clock clock;

    public CustomerIdentityOutboxWorker(
            CustomerIdentityOutboxRepositoryPort outbox,
            NotificationPayloadCryptoPort crypto,
            CustomerIdentityEmailSenderPort sender,
            Clock clock
    ) {

        this.outbox = outbox;
        this.crypto = crypto;
        this.sender = sender;
        this.clock = clock;
    }

    public int processBatch() {

        outbox.cancelUnavailable(clock.instant());

        int processed = 0;

        for (int index = 0; index < BATCH_SIZE; index++) {

            Instant now = clock.instant();

            var candidate = outbox.claim(
                    now,
                    now.plus(LEASE)
            );

            if (candidate.isEmpty()) {
                break;
            }

            process(candidate.orElseThrow());

            processed++;
        }

        return processed;
    }

    private void process(
            CustomerIdentityOutboxMessage candidate
    ) {

        if (!outbox.isDeliverable(
                candidate.id(),
                candidate.leaseId(),
                clock.instant()
        )) {

            outbox.cancel(
                    candidate.id(),
                    candidate.leaseId()
            );

            return;
        }

        try {

            NotificationMessage message =
                    crypto.decrypt(
                            candidate.userId(),
                            candidate.id(),
                            new EncryptedNotificationPayload(
                                    candidate.encryptedPayload(),
                                    candidate.keyVersion()
                            )
                    );

            if (message.channel() != NotificationChannel.EMAIL) {

                outbox.cancel(
                        candidate.id(),
                        candidate.leaseId()
                );

                return;
            }

            if (!outbox.isDeliverable(
                    candidate.id(),
                    candidate.leaseId(),
                    clock.instant()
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

            Instant now = clock.instant();

            long delaySeconds = Math.min(
                    300,
                    15L * (1L << (candidate.attempts() - 1))
            );

            outbox.markFailure(
                    candidate.id(),
                    candidate.leaseId(),
                    now,
                    now.plusSeconds(delaySeconds)
            );

            LOGGER.warn(
                    "Identity notification failed: id={}, attempt={}",
                    candidate.id(),
                    candidate.attempts()
            );

            return;
        }

        boolean marked = outbox.markSent(
                candidate.id(),
                candidate.leaseId(),
                clock.instant()
        );

        if (!marked) {

            LOGGER.warn(
                    "Identity notification lease lost: id={}",
                    candidate.id()
            );
        }
    }
}
