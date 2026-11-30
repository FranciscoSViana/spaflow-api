package com.spaflow.professional.domain.model;

import com.spaflow.professional.domain.exception.ProfessionalDomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfessionalServiceTest {

    private final UUID tenantId = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    private final UUID serviceId = UUID.randomUUID();

    private static final BigDecimal DEFAULT_PRICE =
            new BigDecimal("180.00");

    private static final BigDecimal CUSTOM_PRICE =
            new BigDecimal("250.00");

    // =========================================================
    // CRIAÇÃO
    // =========================================================

    @Test
    void shouldCreateProfessionalServiceWithoutCustomization() {

        ProfessionalService service = create(
                null,
                null
        );

        assertThat(service.tenantId())
                .isEqualTo(tenantId);

        assertThat(service.professionalId())
                .isEqualTo(professionalId);

        assertThat(service.serviceId())
                .isEqualTo(serviceId);

        assertThat(service.customPrice())
                .isNull();

        assertThat(service.customDurationMinutes())
                .isNull();

        assertThat(service.createdAt())
                .isNotNull();
    }

    @Test
    void shouldCreateProfessionalServiceWithCustomization() {

        ProfessionalService service = create(
                CUSTOM_PRICE,
                90
        );

        assertThat(service.customPrice())
                .isEqualByComparingTo(CUSTOM_PRICE);

        assertThat(service.customDurationMinutes())
                .isEqualTo(90);
    }

    // =========================================================
    // DURAÇÃO PERSONALIZADA
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            6,
            30,
            60,
            240,
            479,
            480
    })
    void shouldAcceptValidCustomDuration(int duration) {

        ProfessionalService service = create(
                null,
                duration
        );

        assertThat(service.customDurationMinutes())
                .isEqualTo(duration);

        assertThat(service.effectiveDuration(60))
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
            600,
            1440,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidCustomDuration(int duration) {

        assertThatThrownBy(() ->
                create(null, duration)
        )
                .isInstanceOf(ProfessionalDomainException.class)
                .hasMessage(
                        "Duração personalizada inválida."
                );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            60,
            480
    })
    void shouldUseDefaultDurationWhenCustomizationIsNull(
            int defaultDuration
    ) {

        ProfessionalService service = create(
                null,
                null
        );

        assertThat(service.effectiveDuration(defaultDuration))
                .isEqualTo(defaultDuration);
    }

    @Test
    void shouldPreferCustomDurationOverDefaultDuration() {

        ProfessionalService service = create(
                null,
                120
        );

        assertThat(service.effectiveDuration(60))
                .isEqualTo(120);
    }

    @Test
    void shouldAcceptCustomDurationLowerThanDefaultDuration() {

        ProfessionalService service = create(
                null,
                30
        );

        assertThat(service.effectiveDuration(60))
                .isEqualTo(30);
    }

    // =========================================================
    // PREÇO PERSONALIZADO
    // =========================================================

    @Test
    void shouldUseDefaultPriceWhenCustomizationIsNull() {

        ProfessionalService service = create(
                null,
                90
        );

        assertThat(service.effectivePrice(DEFAULT_PRICE))
                .isEqualByComparingTo(DEFAULT_PRICE);
    }

    @Test
    void shouldPreferCustomPriceOverDefaultPrice() {

        ProfessionalService service = create(
                CUSTOM_PRICE,
                null
        );

        assertThat(service.effectivePrice(DEFAULT_PRICE))
                .isEqualByComparingTo(CUSTOM_PRICE);
    }

    @Test
    void shouldAcceptZeroCustomPrice() {

        ProfessionalService service = create(
                BigDecimal.ZERO,
                null
        );

        assertThat(service.effectivePrice(DEFAULT_PRICE))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void shouldAcceptMaximumCustomPrice() {

        BigDecimal maximumPrice =
                new BigDecimal("9999999999.99");

        ProfessionalService service = create(
                maximumPrice,
                null
        );

        assertThat(service.customPrice())
                .isEqualByComparingTo(maximumPrice);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "-0.01",
            "-100.00",
            "10.001",
            "10000000000.00"
    })
    void shouldRejectInvalidCustomPrice(String value) {

        assertThatThrownBy(() ->
                create(
                        new BigDecimal(value),
                        null
                )
        )
                .isInstanceOf(ProfessionalDomainException.class)
                .hasMessage(
                        "Preço personalizado inválido."
                );
    }

    // =========================================================
    // IDENTIFICAÇÃO E RECONSTRUÇÃO DO DOMÍNIO
    // =========================================================

    @Test
    void shouldRejectMissingTenant() {

        assertThatThrownBy(() ->
                ProfessionalService.create(
                        null,
                        professionalId,
                        serviceId,
                        null,
                        null
                )
        )
                .isInstanceOf(ProfessionalDomainException.class)
                .hasMessage(
                        "Identificação da especialidade inválida."
                );
    }

    @Test
    void shouldRejectMissingProfessional() {

        assertThatThrownBy(() ->
                ProfessionalService.create(
                        tenantId,
                        null,
                        serviceId,
                        null,
                        null
                )
        )
                .isInstanceOf(ProfessionalDomainException.class)
                .hasMessage(
                        "Identificação da especialidade inválida."
                );
    }

    @Test
    void shouldRejectMissingService() {

        assertThatThrownBy(() ->
                ProfessionalService.create(
                        tenantId,
                        professionalId,
                        null,
                        null,
                        null
                )
        )
                .isInstanceOf(ProfessionalDomainException.class)
                .hasMessage(
                        "Identificação da especialidade inválida."
                );
    }

    @Test
    void shouldRejectMissingCreationDate() {

        assertThatThrownBy(() ->
                new ProfessionalService(
                        tenantId,
                        professionalId,
                        serviceId,
                        null,
                        null,
                        null
                )
        )
                .isInstanceOf(ProfessionalDomainException.class)
                .hasMessage(
                        "Identificação da especialidade inválida."
                );
    }

    @Test
    void shouldPreserveDataWhenReconstructingProfessionalService() {

        Instant createdAt =
                Instant.parse("2026-11-20T12:00:00Z");

        ProfessionalService service =
                new ProfessionalService(
                        tenantId,
                        professionalId,
                        serviceId,
                        CUSTOM_PRICE,
                        480,
                        createdAt
                );

        assertThat(service.tenantId())
                .isEqualTo(tenantId);

        assertThat(service.professionalId())
                .isEqualTo(professionalId);

        assertThat(service.serviceId())
                .isEqualTo(serviceId);

        assertThat(service.customPrice())
                .isEqualByComparingTo(CUSTOM_PRICE);

        assertThat(service.customDurationMinutes())
                .isEqualTo(480);

        assertThat(service.createdAt())
                .isEqualTo(createdAt);
    }

    @Test
    void shouldRejectInvalidDurationWhenReconstructingDomain() {

        assertThatThrownBy(() ->
                new ProfessionalService(
                        tenantId,
                        professionalId,
                        serviceId,
                        CUSTOM_PRICE,
                        481,
                        Instant.now()
                )
        )
                .isInstanceOf(ProfessionalDomainException.class)
                .hasMessage(
                        "Duração personalizada inválida."
                );
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private ProfessionalService create(
            BigDecimal customPrice,
            Integer customDuration
    ) {

        return ProfessionalService.create(
                tenantId,
                professionalId,
                serviceId,
                customPrice,
                customDuration
        );
    }
}
