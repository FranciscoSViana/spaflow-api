package com.spaflow.customer.adapter.in.scheduler;

import com.spaflow.customer.application.usecase.OtpNotificationWorker;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OtpNotificationSchedulerTest {

    @Mock
    private OtpNotificationWorker worker;

    private OtpNotificationScheduler scheduler;

    @BeforeEach
    void setUp() {

        scheduler =
                new OtpNotificationScheduler(worker);
    }

    // CT04 — Recuperação após falha de processamento

    @Test
    void shouldAllowSubsequentExecutionAfterWorkerFailure() {

        doThrow(
                new IllegalStateException(
                        "Simulated persistence failure"
                )
        )
                .doNothing()
                .when(worker)
                .process();

        assertThatCode(scheduler::execute)
                .doesNotThrowAnyException();

        assertThatCode(scheduler::execute)
                .doesNotThrowAnyException();

        verify(worker, times(2))
                .process();
    }
}
