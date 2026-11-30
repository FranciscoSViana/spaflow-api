package com.spaflow.shared.validation;

import com.spaflow.professional.adapter.in.web.dto.ProfessionalServiceRequest;
import com.spaflow.service.adapter.in.web.dto.SpaServiceRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceDurationRequestValidationTest {

    private static ValidatorFactory validatorFactory;

    private static Validator validator;

    @BeforeAll
    static void initializeValidator() {

        validatorFactory =
                Validation.buildDefaultValidatorFactory();

        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {

        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    // =========================================================
    // CATÁLOGO
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {5, 60, 480})
    void shouldAcceptValidServiceDuration(int duration) {

        SpaServiceRequest request = serviceRequest(
                duration,
                0,
                0
        );

        assertThat(validator.validate(request))
                .isEmpty();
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
    void shouldRejectInvalidServiceDuration(int duration) {

        SpaServiceRequest request = serviceRequest(
                duration,
                0,
                0
        );

        assertOnlyInvalidProperty(
                request,
                "durationMinutes"
        );
    }

    @Test
    void shouldRejectNullServiceDuration() {

        SpaServiceRequest request = serviceRequest(
                null,
                0,
                0
        );

        assertOnlyInvalidProperty(
                request,
                "durationMinutes"
        );
    }

    @Test
    void shouldAcceptNullServiceBuffers() {

        SpaServiceRequest request = serviceRequest(
                60,
                null,
                null
        );

        assertThat(validator.validate(request))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 15, 240})
    void shouldAcceptValidServiceBuffers(int buffer) {

        SpaServiceRequest request = serviceRequest(
                60,
                buffer,
                buffer
        );

        assertThat(validator.validate(request))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidBeforeBuffer(int buffer) {

        SpaServiceRequest request = serviceRequest(
                60,
                buffer,
                0
        );

        assertOnlyInvalidProperty(
                request,
                "bufferBeforeMinutes"
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidAfterBuffer(int buffer) {

        SpaServiceRequest request = serviceRequest(
                60,
                0,
                buffer
        );

        assertOnlyInvalidProperty(
                request,
                "bufferAfterMinutes"
        );
    }

    @Test
    void shouldAcceptMaximumCombinedDuration() {

        SpaServiceRequest request = serviceRequest(
                480,
                240,
                240
        );

        assertThat(validator.validate(request))
                .isEmpty();
    }

    // =========================================================
    // PROFISSIONAIS
    // =========================================================

    @Test
    void shouldAcceptNullCustomDuration() {

        ProfessionalServiceRequest request =
                professionalRequest(null);

        assertThat(validator.validate(request))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 60, 480})
    void shouldAcceptValidCustomDuration(int duration) {

        ProfessionalServiceRequest request =
                professionalRequest(duration);

        assertThat(validator.validate(request))
                .isEmpty();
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
    void shouldRejectInvalidCustomDuration(int duration) {

        ProfessionalServiceRequest request =
                professionalRequest(duration);

        assertOnlyInvalidProperty(
                request,
                "customDurationMinutes"
        );
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private static SpaServiceRequest serviceRequest(
            Integer duration,
            Integer before,
            Integer after
    ) {

        return new SpaServiceRequest(
                UUID.randomUUID(),
                "Massagem Relaxante",
                "Tratamento corporal",
                duration,
                before,
                after,
                new BigDecimal("180.00")
        );
    }

    private static ProfessionalServiceRequest professionalRequest(
            Integer customDuration
    ) {

        return new ProfessionalServiceRequest(
                UUID.randomUUID(),
                null,
                customDuration
        );
    }

    private static <T> void assertOnlyInvalidProperty(
            T request,
            String expectedProperty
    ) {

        Set<ConstraintViolation<T>> violations =
                validator.validate(request);

        assertThat(violations)
                .hasSize(1);

        assertThat(violations)
                .extracting(violation ->
                        violation.getPropertyPath().toString()
                )
                .containsExactly(expectedProperty);
    }
}
