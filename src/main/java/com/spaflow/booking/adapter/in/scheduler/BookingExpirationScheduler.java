package com.spaflow.booking.adapter.in.scheduler;

import com.spaflow.booking.application.usecase.ExpirePendingBookingsUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "spaflow.booking.expiration.enabled",
        havingValue = "true"
)
public class BookingExpirationScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(BookingExpirationScheduler.class);

    private static final int BATCH_SIZE = 100;

    private final ExpirePendingBookingsUseCase useCase;

    public BookingExpirationScheduler(
            ExpirePendingBookingsUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @Scheduled(
            fixedDelayString =
                    "${spaflow.booking.expiration.delay-ms:60000}"
    )
    public void expirePendingBookings() {

        int expired = useCase.execute(BATCH_SIZE);

        if (expired > 0) {
            log.info(
                    "Agendamentos expirados automaticamente: {}",
                    expired
            );
        }
    }
}
