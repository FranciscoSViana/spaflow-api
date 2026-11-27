package com.spaflow.shared.support;

import java.time.*;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public final class MutableClock extends Clock {

    private final AtomicReference<Instant> current;
    private final ZoneId zone;

    public MutableClock(Instant initialInstant) {

        this(
                new AtomicReference<>(
                        Objects.requireNonNull(initialInstant)
                ),
                ZoneOffset.UTC
        );
    }

    private MutableClock(
            AtomicReference<Instant> current,
            ZoneId zone
    ) {

        this.current = Objects.requireNonNull(current);
        this.zone = Objects.requireNonNull(zone);
    }

    @Override
    public ZoneId getZone() {

        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {

        return new MutableClock(
                current,
                zone
        );
    }

    @Override
    public Instant instant() {

        return current.get();
    }

    public void setInstant(Instant instant) {

        current.set(
                Objects.requireNonNull(instant)
        );
    }

    public Instant advance(Duration duration) {

        Objects.requireNonNull(duration);

        if (duration.isNegative()) {

            throw new IllegalArgumentException(
                    "A duração não pode ser negativa."
            );
        }

        return current.updateAndGet(
                instant -> instant.plus(duration)
        );
    }

    public void reset() {

        current.set(Instant.now());
    }
}
