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

        // O record original permanece imutável.
        assertThat(original.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(original.bufferAfterMinutes())
                .isEqualTo(15);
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

    private SpaService createService(
            int bufferBefore,
            int bufferAfter
    ) {
        return SpaService.create(
                tenantId,
                categoryId,
                "Massagem Relaxante",
                "Tratamento corporal",
                60,
                bufferBefore,
                bufferAfter,
                PRICE
        );
    }
}
