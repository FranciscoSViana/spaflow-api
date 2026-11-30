package com.spaflow.service.domain.model;

import com.spaflow.service.domain.exception.ServiceDomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpaServiceTest {

    private final UUID tenantId = UUID.randomUUID();

    private final UUID categoryId = UUID.randomUUID();

    private static final BigDecimal PRICE =
            new BigDecimal("180.00");

    // =========================================================
    // CRIAÇÃO E DURAÇÃO
    // =========================================================

    @Test
    void shouldCreateServiceWithBuffers() {

        SpaService service = createService(10, 15);

        assertThat(service.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(service.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(service.durationMinutes())
                .isEqualTo(60);

        assertThat(service.totalOccupiedMinutes())
                .isEqualTo(85);

        assertThat(service.price())
                .isEqualByComparingTo(PRICE);

        assertThat(service.status())
                .isEqualTo(ServiceStatus.ACTIVE);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            6,
            60,
            240,
            479,
            480
    })
    void shouldAcceptValidDuration(int duration) {

        SpaService service = createService(
                duration,
                0,
                0
        );

        assertThat(service.durationMinutes())
                .isEqualTo(duration);

        assertThat(service.totalOccupiedMinutes())
                .isEqualTo(duration);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            4,
            481,
            1440,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidDuration(int duration) {

        assertThatThrownBy(() ->
                createService(duration, 0, 0)
        )
                .isInstanceOf(ServiceDomainException.class)
                .hasMessage(
                        "A duração deve estar entre 5 e 480 minutos."
                );
    }

    @Test
    void shouldAcceptMaximumOccupiedDuration() {

        SpaService service = createService(
                480,
                240,
                240
        );

        assertThat(service.durationMinutes())
                .isEqualTo(480);

        assertThat(service.bufferBeforeMinutes())
                .isEqualTo(240);

        assertThat(service.bufferAfterMinutes())
                .isEqualTo(240);

        assertThat(service.totalOccupiedMinutes())
                .isEqualTo(960);
    }

    // =========================================================
    // BUFFERS
    // =========================================================

    @Test
    void shouldAcceptZeroBuffers() {

        SpaService service = createService(0, 0);

        assertThat(service.bufferBeforeMinutes())
                .isZero();

        assertThat(service.bufferAfterMinutes())
                .isZero();

        assertThat(service.totalOccupiedMinutes())
                .isEqualTo(60);
    }

    @Test
    void shouldAcceptMaximumBuffers() {

        SpaService service = createService(240, 240);

        assertThat(service.bufferBeforeMinutes())
                .isEqualTo(240);

        assertThat(service.bufferAfterMinutes())
                .isEqualTo(240);

        assertThat(service.totalOccupiedMinutes())
                .isEqualTo(540);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, -10, 241, 1000})
    void shouldRejectInvalidBufferBefore(int invalidBuffer) {

        assertThatThrownBy(() ->
                createService(invalidBuffer, 15)
        )
                .isInstanceOf(ServiceDomainException.class)
                .hasMessageContaining("Buffer anterior");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, -10, 241, 1000})
    void shouldRejectInvalidBufferAfter(int invalidBuffer) {

        assertThatThrownBy(() ->
                createService(10, invalidBuffer)
        )
                .isInstanceOf(ServiceDomainException.class)
                .hasMessageContaining("Buffer posterior");
    }

    // =========================================================
    // ATUALIZAÇÃO
    // =========================================================

    @Test
    void shouldUpdateServiceBuffers() {

        SpaService original = createService(10, 15);

        SpaService updated = original.update(
                categoryId,
                "Massagem Terapêutica",
                "Descrição atualizada",
                90,
                20,
                30,
                new BigDecimal("250.00")
        );

        assertThat(updated.id())
                .isEqualTo(original.id());

        assertThat(updated.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(updated.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(updated.bufferBeforeMinutes())
                .isEqualTo(20);

        assertThat(updated.bufferAfterMinutes())
                .isEqualTo(30);

        assertThat(updated.totalOccupiedMinutes())
                .isEqualTo(140);

        assertThat(original.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(original.bufferAfterMinutes())
                .isEqualTo(15);
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 480})
    void shouldUpdateServiceToValidDurationBoundary(
            int duration
    ) {

        SpaService original = createService(10, 15);

        SpaService updated = original.update(
                categoryId,
                original.name(),
                original.description(),
                duration,
                original.bufferBeforeMinutes(),
                original.bufferAfterMinutes(),
                original.price()
        );

        assertThat(updated.id())
                .isEqualTo(original.id());

        assertThat(updated.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(updated.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(updated.durationMinutes())
                .isEqualTo(duration);

        assertThat(updated.totalOccupiedMinutes())
                .isEqualTo(duration + 25);

        assertThat(original.durationMinutes())
                .isEqualTo(60);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            4,
            481,
            1440,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidDurationDuringUpdate(
            int duration
    ) {

        SpaService original = createService(10, 15);

        assertThatThrownBy(() ->
                original.update(
                        categoryId,
                        original.name(),
                        original.description(),
                        duration,
                        original.bufferBeforeMinutes(),
                        original.bufferAfterMinutes(),
                        original.price()
                )
        )
                .isInstanceOf(ServiceDomainException.class)
                .hasMessage(
                        "A duração deve estar entre 5 e 480 minutos."
                );

        assertThat(original.durationMinutes())
                .isEqualTo(60);

        assertThat(original.totalOccupiedMinutes())
                .isEqualTo(85);
    }

    @Test
    void shouldRemoveBuffersWhenUpdatedToZero() {

        SpaService original = createService(10, 15);

        SpaService updated = original.update(
                categoryId,
                original.name(),
                original.description(),
                original.durationMinutes(),
                0,
                0,
                original.price()
        );

        assertThat(updated.bufferBeforeMinutes())
                .isZero();

        assertThat(updated.bufferAfterMinutes())
                .isZero();

        assertThat(updated.totalOccupiedMinutes())
                .isEqualTo(60);
    }

    @Test
    void shouldRejectInvalidBufferDuringUpdate() {

        SpaService original = createService(10, 15);

        assertThatThrownBy(() ->
                original.update(
                        categoryId,
                        original.name(),
                        original.description(),
                        60,
                        241,
                        15,
                        PRICE
                )
        )
                .isInstanceOf(ServiceDomainException.class)
                .hasMessageContaining("Buffer anterior");
    }

    @Test
    void shouldRejectInvalidAfterBufferDuringUpdate() {

        SpaService original = createService(10, 15);

        assertThatThrownBy(() ->
                original.update(
                        categoryId,
                        original.name(),
                        original.description(),
                        60,
                        10,
                        241,
                        PRICE
                )
        )
                .isInstanceOf(ServiceDomainException.class)
                .hasMessageContaining("Buffer posterior");
    }

    // =========================================================
    // STATUS
    // =========================================================

    @Test
    void shouldPreserveBuffersWhenChangingStatus() {

        SpaService original = createService(10, 15);

        SpaService inactive = original.changeStatus(
                ServiceStatus.INACTIVE
        );

        assertThat(inactive.status())
                .isEqualTo(ServiceStatus.INACTIVE);

        assertThat(inactive.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(inactive.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(inactive.totalOccupiedMinutes())
                .isEqualTo(85);
    }

    @Test
    void shouldPreserveMaximumDurationWhenChangingStatus() {

        SpaService original = createService(
                480,
                240,
                240
        );

        SpaService inactive = original.changeStatus(
                ServiceStatus.INACTIVE
        );

        assertThat(inactive.status())
                .isEqualTo(ServiceStatus.INACTIVE);

        assertThat(inactive.durationMinutes())
                .isEqualTo(480);

        assertThat(inactive.totalOccupiedMinutes())
                .isEqualTo(960);

        assertThat(inactive.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(original.status())
                .isEqualTo(ServiceStatus.ACTIVE);
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private SpaService createService(
            int bufferBefore,
            int bufferAfter
    ) {

        return createService(
                60,
                bufferBefore,
                bufferAfter
        );
    }

    private SpaService createService(
            int duration,
            int bufferBefore,
            int bufferAfter
    ) {

        return SpaService.create(
                tenantId,
                categoryId,
                "Massagem Relaxante",
                "Tratamento corporal",
                duration,
                bufferBefore,
                bufferAfter,
                PRICE
        );
    }
}
