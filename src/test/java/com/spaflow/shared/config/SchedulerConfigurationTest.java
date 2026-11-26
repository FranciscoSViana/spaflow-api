package com.spaflow.shared.config;

import com.spaflow.booking.adapter.in.scheduler.BookingExpirationScheduler;
import com.spaflow.booking.application.usecase.ExpirePendingBookingsUseCase;
import com.spaflow.shared.adapter.in.scheduler.RateLimitCleanupScheduler;
import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

class SchedulerConfigurationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

    private static final String BOOKING_ENABLED = "spaflow.booking.expiration.enabled";

    private static final String CLEANUP_ENABLED = "spaflow.security.rate-limit.cleanup.enabled";

    private final ExpirePendingBookingsUseCase expirationUseCase = mock(ExpirePendingBookingsUseCase.class);

    private final RateLimitRepositoryPort rateLimitRepository = mock(RateLimitRepositoryPort.class);

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            BookingSchedulingConfiguration.class,
                            BookingExpirationScheduler.class,
                            RateLimitCleanupScheduler.class
                    )
                    .withBean(
                            ExpirePendingBookingsUseCase.class,
                            () -> expirationUseCase
                    )
                    .withBean(
                            RateLimitRepositoryPort.class,
                            () -> rateLimitRepository
                    )
                    .withPropertyValues(
                            "spaflow.booking.expiration.delay-ms=100",
                            "spaflow.security.rate-limit.cleanup.delay-ms=100"
                    );

    @Test
    void shouldDisableBothSchedulersWhenPropertiesAreFalse() {

        contextRunner
                .withPropertyValues(
                        BOOKING_ENABLED + "=false",
                        CLEANUP_ENABLED + "=false"
                )
                .run(context -> {

                    assertThat(context)
                            .hasNotFailed()
                            .doesNotHaveBean(
                                    BookingExpirationScheduler.class
                            )
                            .doesNotHaveBean(
                                    RateLimitCleanupScheduler.class
                            );

                    verifyNoInteractions(
                            expirationUseCase,
                            rateLimitRepository
                    );
                });
    }

    @Test
    void shouldRespectDefaultActivationRules() {

        contextRunner.run(context -> {

            assertThat(context)
                    .hasNotFailed()
                    .doesNotHaveBean(
                            BookingExpirationScheduler.class
                    )
                    .hasSingleBean(
                            RateLimitCleanupScheduler.class
                    );

            await()
                    .atMost(TIMEOUT)
                    .pollInterval(POLL_INTERVAL)
                    .untilAsserted(() ->
                            verify(
                                    rateLimitRepository,
                                    atLeastOnce()
                            ).deleteExpired(1000)
                    );

            verifyNoInteractions(expirationUseCase);
        });
    }

    @Test
    void shouldAutomaticallyExecuteBookingExpiration() {

        contextRunner
                .withPropertyValues(
                        BOOKING_ENABLED + "=true",
                        CLEANUP_ENABLED + "=false"
                )
                .run(context -> {

                    assertThat(context)
                            .hasNotFailed()
                            .hasSingleBean(
                                    BookingExpirationScheduler.class
                            )
                            .doesNotHaveBean(
                                    RateLimitCleanupScheduler.class
                            );

                    await()
                            .atMost(TIMEOUT)
                            .pollInterval(POLL_INTERVAL)
                            .untilAsserted(() ->
                                    verify(
                                            expirationUseCase,
                                            atLeast(2)
                                    ).execute(100)
                            );

                    verifyNoInteractions(rateLimitRepository);
                });
    }

    @Test
    void shouldAutomaticallyExecuteRateLimitCleanup() {

        contextRunner
                .withPropertyValues(
                        BOOKING_ENABLED + "=false",
                        CLEANUP_ENABLED + "=true"
                )
                .run(context -> {

                    assertThat(context)
                            .hasNotFailed()
                            .hasSingleBean(
                                    RateLimitCleanupScheduler.class
                            )
                            .doesNotHaveBean(
                                    BookingExpirationScheduler.class
                            );

                    await()
                            .atMost(TIMEOUT)
                            .pollInterval(POLL_INTERVAL)
                            .untilAsserted(() ->
                                    verify(
                                            rateLimitRepository,
                                            atLeast(2)
                                    ).deleteExpired(1000)
                            );

                    verifyNoInteractions(expirationUseCase);
                });
    }

    @Test
    void shouldContinueSchedulingBookingExpirationAfterFailure() {

        when(expirationUseCase.execute(100))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated expiration failure"
                        )
                )
                .thenReturn(0);

        contextRunner
                .withPropertyValues(
                        BOOKING_ENABLED + "=true",
                        CLEANUP_ENABLED + "=false"
                )
                .run(context -> {

                    assertThat(context)
                            .hasNotFailed()
                            .hasSingleBean(
                                    BookingExpirationScheduler.class
                            );

                    await()
                            .atMost(TIMEOUT)
                            .pollInterval(POLL_INTERVAL)
                            .untilAsserted(() ->
                                    verify(
                                            expirationUseCase,
                                            atLeast(2)
                                    ).execute(100)
                            );
                });
    }

    @Test
    void shouldContinueSchedulingRateLimitCleanupAfterFailure() {

        when(rateLimitRepository.deleteExpired(1000))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated cleanup failure"
                        )
                )
                .thenReturn(0);

        contextRunner
                .withPropertyValues(
                        BOOKING_ENABLED + "=false",
                        CLEANUP_ENABLED + "=true"
                )
                .run(context -> {

                    assertThat(context)
                            .hasNotFailed()
                            .hasSingleBean(
                                    RateLimitCleanupScheduler.class
                            );

                    await()
                            .atMost(TIMEOUT)
                            .pollInterval(POLL_INTERVAL)
                            .untilAsserted(() ->
                                    verify(
                                            rateLimitRepository,
                                            atLeast(2)
                                    ).deleteExpired(1000)
                            );
                });
    }
}
