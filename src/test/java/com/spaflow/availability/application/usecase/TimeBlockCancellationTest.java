package com.spaflow.availability.application.usecase;

import com.spaflow.availability.domain.model.TimeBlock;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TimeBlockCancellationTest {

    private static final Instant START =
            Instant.parse("2030-01-10T14:00:00Z");

    private static final Instant END =
            START.plusSeconds(3600);

    @Test
    void shouldPreserveOriginalConstructor() {

        TimeBlock block = new TimeBlock(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                START,
                END,
                "Folga"
        );

        assertThat(block.isCancelled()).isFalse();
        assertThat(block.cancelledAt()).isNull();
        assertThat(block.cancelledBy()).isNull();
    }

    @Test
    void shouldRepresentCancelledBlock() {

        UUID actor = UUID.randomUUID();

        Instant cancelledAt = START.minusSeconds(3600);

        TimeBlock block = new TimeBlock(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                START,
                END,
                "Folga",
                cancelledAt,
                actor
        );

        assertThat(block.isCancelled()).isTrue();

        assertThat(block.cancelledAt())
                .isEqualTo(cancelledAt);

        assertThat(block.cancelledBy())
                .isEqualTo(actor);
    }

    @Test
    void shouldRejectCancellationWithoutActor() {

        assertThatThrownBy(() -> new TimeBlock(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                START,
                END,
                null,
                START.minusSeconds(3600),
                null
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectActorWithoutCancellationDate() {

        assertThatThrownBy(() -> new TimeBlock(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                START,
                END,
                null,
                null,
                UUID.randomUUID()
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldConsiderEndBoundaryAsEnded() {

        TimeBlock block = new TimeBlock(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                START,
                END,
                null
        );

        assertThat(block.isEnded(END.minusSeconds(1)))
                .isFalse();

        assertThat(block.isEnded(END))
                .isTrue();

        assertThat(block.isEnded(END.plusSeconds(1)))
                .isTrue();
    }
}
