package com.spaflow.notification.application;

import com.spaflow.notification.application.config.BookingReminderReconciliationProperties;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCandidate;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCursor;
import com.spaflow.notification.application.port.out.ReminderReconciliationConfigurationPort;
import com.spaflow.notification.application.port.out.ReminderReconciliationConfigurationPort.ReminderConfiguration;
import com.spaflow.notification.application.service.BookingReminderReconciliationCoordinator;
import com.spaflow.notification.application.service.BookingReminderReconciliationService;
import com.spaflow.notification.application.service.BookingReminderReconciliationService.Outcome;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingReminderReconciliationCoordinatorTest {

    private static final UUID TENANT_A =
            UUID.randomUUID();

    private static final UUID TENANT_B =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-08T15:00:00Z");

    private static final ReminderConfiguration CONFIG_A =
            new ReminderConfiguration(
                    TENANT_A,
                    NotificationChannel.EMAIL
            );

    private static final ReminderConfiguration CONFIG_B =
            new ReminderConfiguration(
                    TENANT_B,
                    NotificationChannel.SMS
            );

    private ReminderReconciliationConfigurationPort configurations;

    private BookingReminderReconciliationPort candidates;

    private BookingReminderReconciliationService reconciliation;

    private DatabaseTimePort databaseTime;

    private BookingReminderReconciliationCoordinator coordinator;

    @BeforeEach
    void setUp() {

        configurations = mock(
                ReminderReconciliationConfigurationPort.class
        );

        candidates = mock(
                BookingReminderReconciliationPort.class
        );

        reconciliation = mock(
                BookingReminderReconciliationService.class
        );

        databaseTime = mock(
                DatabaseTimePort.class
        );

        when(databaseTime.now())
                .thenReturn(NOW);

        coordinator = coordinator(
                true,
                2,
                2
        );
    }

    @Test
    void shouldNotRunWhenDisabled() {

        var disabled = coordinator(
                false,
                2,
                2
        );

        disabled.runCycle();

        verifyNoInteractions(
                configurations,
                candidates,
                reconciliation,
                databaseTime
        );
    }

    @Test
    void shouldHandleEmptyConfigurations() {

        when(configurations.findEnabledAfter(
                null,
                2
        )).thenReturn(List.of());

        coordinator.runCycle();

        verifyNoInteractions(
                candidates,
                reconciliation,
                databaseTime
        );
    }

    @Test
    void shouldHandleEmptyCandidateBatch() {

        configure(CONFIG_A);

        when(candidates.findCandidates(
                TENANT_A,
                NotificationChannel.EMAIL,
                NOW,
                null,
                2
        )).thenReturn(List.of());

        coordinator.runCycle();

        verifyNoInteractions(reconciliation);
    }

    @Test
    void shouldProcessMissingReminder() {

        configure(CONFIG_A);

        var candidate = candidate(
                CONFIG_A,
                3600
        );

        prepareBatch(
                CONFIG_A,
                candidate
        );

        when(reconciliation.reconcile(candidate))
                .thenReturn(Outcome.ENQUEUED);

        coordinator.runCycle();

        verify(reconciliation)
                .reconcile(candidate);
    }

    @Test
    void shouldProcessReactivatedReminder() {

        configure(CONFIG_A);

        var candidate = candidate(
                CONFIG_A,
                3600
        );

        prepareBatch(
                CONFIG_A,
                candidate
        );

        when(reconciliation.reconcile(candidate))
                .thenReturn(Outcome.REACTIVATED);

        coordinator.runCycle();

        verify(reconciliation)
                .reconcile(candidate);
    }

    @Test
    void shouldContinueAfterCandidateFailure() {

        configure(CONFIG_A);

        var first = candidate(
                CONFIG_A,
                3600
        );

        var second = candidate(
                CONFIG_A,
                7200
        );

        prepareBatch(
                CONFIG_A,
                first,
                second
        );

        when(reconciliation.reconcile(first))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated failure"
                        )
                );

        when(reconciliation.reconcile(second))
                .thenReturn(Outcome.ENQUEUED);

        assertDoesNotThrow(
                coordinator::runCycle
        );

        verify(reconciliation)
                .reconcile(first);

        verify(reconciliation)
                .reconcile(second);
    }

    @Test
    void shouldContinueAfterConfigurationFailure() {

        configure(
                CONFIG_A,
                CONFIG_B
        );

        when(candidates.findCandidates(
                TENANT_A,
                NotificationChannel.EMAIL,
                NOW,
                null,
                2
        )).thenThrow(
                new IllegalStateException(
                        "Simulated query failure"
                )
        );

        var candidate = candidate(
                CONFIG_B,
                3600
        );

        prepareBatch(
                CONFIG_B,
                candidate
        );

        when(reconciliation.reconcile(candidate))
                .thenReturn(Outcome.ENQUEUED);

        coordinator.runCycle();

        verify(reconciliation)
                .reconcile(candidate);
    }

    @Test
    void shouldIsolateTenantAndChannel() {

        configure(
                CONFIG_A,
                CONFIG_B
        );

        var first = candidate(
                CONFIG_A,
                3600
        );

        var second = candidate(
                CONFIG_B,
                7200
        );

        prepareBatch(
                CONFIG_A,
                first
        );

        prepareBatch(
                CONFIG_B,
                second
        );

        when(reconciliation.reconcile(any()))
                .thenReturn(Outcome.ENQUEUED);

        coordinator.runCycle();

        verify(candidates).findCandidates(
                TENANT_A,
                NotificationChannel.EMAIL,
                NOW,
                null,
                2
        );

        verify(candidates).findCandidates(
                TENANT_B,
                NotificationChannel.SMS,
                NOW,
                null,
                2
        );

        verify(reconciliation)
                .reconcile(first);

        verify(reconciliation)
                .reconcile(second);
    }

    @Test
    void shouldRejectCandidateFromAnotherTenant() {

        configure(CONFIG_A);

        var foreign = candidate(
                CONFIG_B,
                3600
        );

        prepareBatch(
                CONFIG_A,
                foreign
        );

        coordinator.runCycle();

        verifyNoInteractions(reconciliation);
    }

    @Test
    void shouldRejectCandidateFromAnotherChannel() {

        configure(CONFIG_A);

        var foreignChannel =
                new ReminderConfiguration(
                        TENANT_A,
                        NotificationChannel.SMS
                );

        prepareBatch(
                CONFIG_A,
                candidate(
                        foreignChannel,
                        3600
                )
        );

        coordinator.runCycle();

        verifyNoInteractions(reconciliation);
    }

    @Test
    void shouldAdvanceConfigurationCursor() {

        configure(
                CONFIG_A,
                CONFIG_B
        );

        when(candidates.findCandidates(
                any(UUID.class),
                any(NotificationChannel.class),
                eq(NOW),
                isNull(),
                eq(2)
        )).thenReturn(List.of());

        when(configurations.findEnabledAfter(
                CONFIG_B,
                2
        )).thenReturn(List.of());

        coordinator.runCycle();

        coordinator.runCycle();

        verify(configurations)
                .findEnabledAfter(
                        CONFIG_B,
                        2
                );
    }

    @Test
    void shouldResetConfigurationCursorAtEnd() {

        configure(
                CONFIG_A,
                CONFIG_B
        );

        when(candidates.findCandidates(
                any(UUID.class),
                any(NotificationChannel.class),
                eq(NOW),
                isNull(),
                eq(2)
        )).thenReturn(List.of());

        when(configurations.findEnabledAfter(
                CONFIG_B,
                2
        )).thenReturn(List.of());

        coordinator.runCycle();

        coordinator.runCycle();

        coordinator.runCycle();

        verify(configurations, times(2))
                .findEnabledAfter(
                        null,
                        2
                );
    }

    @Test
    void shouldAdvanceCandidateCursor() {

        configure(CONFIG_A);

        var first = candidate(
                CONFIG_A,
                3600
        );

        var second = candidate(
                CONFIG_A,
                7200
        );

        prepareBatch(
                CONFIG_A,
                first,
                second
        );

        when(reconciliation.reconcile(any()))
                .thenReturn(Outcome.ENQUEUED);

        var expectedCursor =
                ReminderCursor.from(second);

        when(candidates.findCandidates(
                TENANT_A,
                NotificationChannel.EMAIL,
                NOW,
                expectedCursor,
                2
        )).thenReturn(List.of());

        coordinator.runCycle();

        coordinator.runCycle();

        verify(candidates).findCandidates(
                TENANT_A,
                NotificationChannel.EMAIL,
                NOW,
                expectedCursor,
                2
        );
    }

    @Test
    void shouldAdvanceCursorEvenWhenCandidatesFail() {

        configure(CONFIG_A);

        var first = candidate(
                CONFIG_A,
                3600
        );

        var second = candidate(
                CONFIG_A,
                7200
        );

        prepareBatch(
                CONFIG_A,
                first,
                second
        );

        when(reconciliation.reconcile(any()))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated failure"
                        )
                );

        var expectedCursor =
                ReminderCursor.from(second);

        when(candidates.findCandidates(
                TENANT_A,
                NotificationChannel.EMAIL,
                NOW,
                expectedCursor,
                2
        )).thenReturn(List.of());

        coordinator.runCycle();

        coordinator.runCycle();

        verify(candidates).findCandidates(
                TENANT_A,
                NotificationChannel.EMAIL,
                NOW,
                expectedCursor,
                2
        );
    }

    @Test
    void shouldResetCandidateCursorAfterPartialBatch() {

        configure(CONFIG_A);

        var candidate = candidate(
                CONFIG_A,
                3600
        );

        prepareBatch(
                CONFIG_A,
                candidate
        );

        when(reconciliation.reconcile(candidate))
                .thenReturn(Outcome.INELIGIBLE);

        coordinator.runCycle();

        coordinator.runCycle();

        verify(candidates, times(2))
                .findCandidates(
                        TENANT_A,
                        NotificationChannel.EMAIL,
                        NOW,
                        null,
                        2
                );
    }

    @Test
    void shouldPreventOverlappingLocalCycles() {

        when(configurations.findEnabledAfter(
                null,
                2
        )).thenAnswer(invocation -> {

            coordinator.runCycle();

            return List.of();
        });

        coordinator.runCycle();

        verify(configurations, times(1))
                .findEnabledAfter(
                        null,
                        2
                );
    }

    @Test
    void shouldReleaseExecutionGuardAfterFailure() {

        when(configurations.findEnabledAfter(
                null,
                2
        )).thenThrow(
                new IllegalStateException(
                        "Simulated failure"
                )
        ).thenReturn(List.of());

        assertThrows(
                IllegalStateException.class,
                coordinator::runCycle
        );

        assertDoesNotThrow(
                coordinator::runCycle
        );

        verify(configurations, times(2))
                .findEnabledAfter(
                        null,
                        2
                );
    }

    private BookingReminderReconciliationCoordinator coordinator(
            boolean enabled,
            int batchSize,
            int configurationBatchSize
    ) {

        return new BookingReminderReconciliationCoordinator(
                configurations,
                candidates,
                reconciliation,
                databaseTime,
                new BookingReminderReconciliationProperties(
                        enabled,
                        Duration.ofSeconds(60),
                        batchSize,
                        configurationBatchSize
                )
        );
    }

    private void configure(
            ReminderConfiguration... values
    ) {

        when(configurations.findEnabledAfter(
                null,
                2
        )).thenReturn(
                List.of(values)
        );
    }

    private void prepareBatch(
            ReminderConfiguration configuration,
            ReminderCandidate... values
    ) {

        when(candidates.findCandidates(
                configuration.tenantId(),
                configuration.channel(),
                NOW,
                null,
                2
        )).thenReturn(
                List.of(values)
        );
    }

    private ReminderCandidate candidate(
            ReminderConfiguration configuration,
            long scheduledOffsetSeconds
    ) {

        Instant scheduledAt =
                NOW.plusSeconds(
                        scheduledOffsetSeconds
                );

        return new ReminderCandidate(
                configuration.tenantId(),
                UUID.randomUUID(),
                1L,
                configuration.channel(),
                scheduledAt,
                scheduledAt.plusSeconds(86400),
                null
        );
    }
}
