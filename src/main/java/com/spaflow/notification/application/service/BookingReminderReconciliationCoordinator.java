package com.spaflow.notification.application.service;

import com.spaflow.notification.application.config.BookingReminderReconciliationProperties;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCursor;
import com.spaflow.notification.application.port.out.ReminderReconciliationConfigurationPort;
import com.spaflow.notification.application.port.out.ReminderReconciliationConfigurationPort.ReminderConfiguration;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class BookingReminderReconciliationCoordinator {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    BookingReminderReconciliationCoordinator.class
            );

    private static final int MAX_TRACKED_CONFIGURATIONS =
            10000;

    private final ReminderReconciliationConfigurationPort configurations;

    private final BookingReminderReconciliationPort candidates;

    private final BookingReminderReconciliationService reconciliation;

    private final DatabaseTimePort databaseTime;

    private final BookingReminderReconciliationProperties properties;

    private final AtomicBoolean running =
            new AtomicBoolean(false);

    private final Map<ReminderConfiguration, ReminderCursor>
            candidateCursors = new LinkedHashMap<>(
            16,
            0.75f,
            true
    );

    private ReminderConfiguration configurationCursor;

    public BookingReminderReconciliationCoordinator(
            ReminderReconciliationConfigurationPort configurations,
            BookingReminderReconciliationPort candidates,
            BookingReminderReconciliationService reconciliation,
            DatabaseTimePort databaseTime,
            BookingReminderReconciliationProperties properties
    ) {

        this.configurations =
                Objects.requireNonNull(configurations);

        this.candidates =
                Objects.requireNonNull(candidates);

        this.reconciliation =
                Objects.requireNonNull(reconciliation);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);

        this.properties =
                Objects.requireNonNull(properties);
    }

    @Transactional(propagation = Propagation.NEVER)
    public void runCycle() {

        if (!properties.enabled()) {
            return;
        }

        if (!running.compareAndSet(false, true)) {
            return;
        }

        try {

            processConfigurations();

        } finally {

            running.set(false);
        }
    }

    private void processConfigurations() {

        var enabled = configurations.findEnabledAfter(
                configurationCursor,
                properties.configurationBatchSize()
        );

        if (enabled.isEmpty()) {

            configurationCursor = null;

            return;
        }

        for (ReminderConfiguration configuration : enabled) {

            try {

                processConfiguration(configuration);

            } catch (RuntimeException exception) {

                LOGGER.error(
                        "Reminder reconciliation configuration failed. "
                                + "tenantId={}, channel={}, errorType={}",
                        configuration.tenantId(),
                        configuration.channel(),
                        exception.getClass().getSimpleName()
                );

            } finally {

                configurationCursor = configuration;
            }
        }

        if (enabled.size()
                < properties.configurationBatchSize()) {

            configurationCursor = null;
        }
    }

    private void processConfiguration(
            ReminderConfiguration configuration
    ) {

        ReminderCursor cursor =
                candidateCursors.get(configuration);

        var batch = candidates.findCandidates(
                configuration.tenantId(),
                configuration.channel(),
                databaseTime.now(),
                cursor,
                properties.batchSize()
        );

        if (batch.isEmpty()) {

            candidateCursors.remove(configuration);

            return;
        }

        int enqueued = 0;

        int reactivated = 0;

        int skipped = 0;

        int failures = 0;

        for (var candidate : batch) {

            if (!candidate.tenantId().equals(
                    configuration.tenantId()
            ) || candidate.channel()
                    != configuration.channel()) {

                throw new IllegalStateException(
                        "Reminder candidate configuration mismatch"
                );
            }

            try {

                var outcome = reconciliation.reconcile(
                        candidate
                );

                switch (outcome) {

                    case ENQUEUED -> enqueued++;

                    case REACTIVATED -> reactivated++;

                    default -> skipped++;
                }

            } catch (RuntimeException exception) {

                failures++;

                LOGGER.error(
                        "Reminder reconciliation candidate failed. "
                                + "tenantId={}, bookingId={}, "
                                + "channel={}, errorType={}",
                        candidate.tenantId(),
                        candidate.bookingId(),
                        candidate.channel(),
                        exception.getClass().getSimpleName()
                );

            } finally {

                rememberCursor(
                        configuration,
                        ReminderCursor.from(candidate)
                );
            }
        }

        if (batch.size() < properties.batchSize()) {

            candidateCursors.remove(configuration);
        }

        LOGGER.debug(
                "Reminder reconciliation batch completed. "
                        + "tenantId={}, channel={}, "
                        + "enqueued={}, reactivated={}, "
                        + "skipped={}, failures={}",
                configuration.tenantId(),
                configuration.channel(),
                enqueued,
                reactivated,
                skipped,
                failures
        );
    }

    private void rememberCursor(
            ReminderConfiguration configuration,
            ReminderCursor cursor
    ) {

        candidateCursors.put(
                configuration,
                cursor
        );

        while (candidateCursors.size()
                > MAX_TRACKED_CONFIGURATIONS) {

            var iterator =
                    candidateCursors.keySet().iterator();

            iterator.next();

            iterator.remove();
        }
    }
}
