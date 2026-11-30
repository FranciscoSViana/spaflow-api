package com.spaflow.shared.domain.policy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class ServiceDurationPolicyTest {

    // =========================================================
    // CONSTANTES E CONSISTÊNCIA DA POLÍTICA
    // =========================================================

    @Test
    void shouldExposeExpectedBusinessLimits() {

        assertEquals(
                5,
                ServiceDurationPolicy.MIN_DURATION_MINUTES
        );

        assertEquals(
                480,
                ServiceDurationPolicy.MAX_DURATION_MINUTES
        );

        assertEquals(
                0,
                ServiceDurationPolicy.MIN_BUFFER_MINUTES
        );

        assertEquals(
                240,
                ServiceDurationPolicy.MAX_BUFFER_MINUTES
        );

        assertEquals(
                5,
                ServiceDurationPolicy.MIN_SLOT_STEP_MINUTES
        );

        assertEquals(
                120,
                ServiceDurationPolicy.MAX_SLOT_STEP_MINUTES
        );

        assertEquals(
                15,
                ServiceDurationPolicy.DEFAULT_SLOT_STEP_MINUTES
        );

        assertEquals(
                5,
                ServiceDurationPolicy.MIN_OCCUPIED_MINUTES
        );

        assertEquals(
                960,
                ServiceDurationPolicy.MAX_OCCUPIED_MINUTES
        );
    }

    @Test
    void shouldKeepDefaultSlotStepWithinAllowedLimits() {

        assertTrue(
                ServiceDurationPolicy.isValidSlotStep(
                        ServiceDurationPolicy
                                .DEFAULT_SLOT_STEP_MINUTES
                )
        );
    }

    // =========================================================
    // DURAÇÃO DO SERVIÇO
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            6,
            15,
            60,
            120,
            240,
            479,
            480
    })
    void shouldAcceptValidServiceDuration(
            int durationMinutes
    ) {

        assertTrue(
                ServiceDurationPolicy.isValidDuration(
                        durationMinutes
                )
        );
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
    void shouldRejectInvalidServiceDuration(
            int durationMinutes
    ) {

        assertFalse(
                ServiceDurationPolicy.isValidDuration(
                        durationMinutes
                )
        );
    }

    // =========================================================
    // DURAÇÃO PERSONALIZADA
    // =========================================================

    @Test
    void shouldAcceptNullCustomDuration() {

        assertTrue(
                ServiceDurationPolicy.isValidCustomDuration(
                        null
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            30,
            60,
            240,
            479,
            480
    })
    void shouldAcceptValidCustomDuration(
            int customDurationMinutes
    ) {

        assertTrue(
                ServiceDurationPolicy.isValidCustomDuration(
                        customDurationMinutes
                )
        );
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
    void shouldRejectInvalidCustomDuration(
            int customDurationMinutes
    ) {

        assertFalse(
                ServiceDurationPolicy.isValidCustomDuration(
                        customDurationMinutes
                )
        );
    }

    // =========================================================
    // BUFFERS
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            1,
            5,
            15,
            30,
            60,
            120,
            239,
            240
    })
    void shouldAcceptValidBuffer(
            int bufferMinutes
    ) {

        assertTrue(
                ServiceDurationPolicy.isValidBuffer(
                        bufferMinutes
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            480,
            1440,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidBuffer(
            int bufferMinutes
    ) {

        assertFalse(
                ServiceDurationPolicy.isValidBuffer(
                        bufferMinutes
                )
        );
    }

    // =========================================================
    // INTERVALO ENTRE SLOTS
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            6,
            10,
            15,
            30,
            60,
            119,
            120
    })
    void shouldAcceptValidSlotStep(
            int stepMinutes
    ) {

        assertTrue(
                ServiceDurationPolicy.isValidSlotStep(
                        stepMinutes
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            4,
            121,
            240,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidSlotStep(
            int stepMinutes
    ) {

        assertFalse(
                ServiceDurationPolicy.isValidSlotStep(
                        stepMinutes
                )
        );
    }

    // =========================================================
    // VALIDAÇÃO COMPOSTA DA OCUPAÇÃO
    // =========================================================

    @ParameterizedTest
    @CsvSource({
            "5,   0,   0",
            "60,  0,   0",
            "60,  15,  30",
            "60,  240, 0",
            "60,  0,   240",
            "480, 0,   0",
            "480, 240, 240"
    })
    void shouldAcceptValidScheduleDuration(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        assertTrue(
                ServiceDurationPolicy.isValidScheduleDuration(
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes
                )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "-1,  0,   0",
            "0,   0,   0",
            "4,   0,   0",
            "481, 0,   0",
            "60,  -1,  0",
            "60,  241, 0",
            "60,  0,   -1",
            "60,  0,   241",
            "481, 241, 241"
    })
    void shouldRejectInvalidScheduleDuration(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        assertFalse(
                ServiceDurationPolicy.isValidScheduleDuration(
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes
                )
        );
    }

    // =========================================================
    // CÁLCULO DA OCUPAÇÃO FÍSICA
    // =========================================================

    @ParameterizedTest
    @CsvSource({
            "5,   0,   0,   5",
            "60,  0,   0,   60",
            "60,  15,  30,  105",
            "60,  240, 0,   300",
            "60,  0,   240, 300",
            "120, 30,  60,  210",
            "480, 0,   0,   480",
            "480, 240, 240, 960"
    })
    void shouldCalculateTotalOccupiedMinutes(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int expectedTotal
    ) {

        int result =
                ServiceDurationPolicy.totalOccupiedMinutes(
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes
                );

        assertEquals(
                expectedTotal,
                result
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            4,
            481,
            Integer.MAX_VALUE
    })
    void shouldRejectTotalCalculationWithInvalidDuration(
            int durationMinutes
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> ServiceDurationPolicy
                                .totalOccupiedMinutes(
                                        durationMinutes,
                                        0,
                                        0
                                )
                );

        assertEquals(
                ServiceDurationPolicy.durationValidationMessage(),
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectTotalCalculationWithInvalidBeforeBuffer(
            int bufferBeforeMinutes
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> ServiceDurationPolicy
                                .totalOccupiedMinutes(
                                        60,
                                        bufferBeforeMinutes,
                                        0
                                )
                );

        assertEquals(
                ServiceDurationPolicy.bufferValidationMessage(
                        "Buffer anterior"
                ),
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectTotalCalculationWithInvalidAfterBuffer(
            int bufferAfterMinutes
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> ServiceDurationPolicy
                                .totalOccupiedMinutes(
                                        60,
                                        0,
                                        bufferAfterMinutes
                                )
                );

        assertEquals(
                ServiceDurationPolicy.bufferValidationMessage(
                        "Buffer posterior"
                ),
                exception.getMessage()
        );
    }

    @Test
    void shouldCalculateMinimumOccupiedDuration() {

        int result =
                ServiceDurationPolicy.totalOccupiedMinutes(
                        ServiceDurationPolicy.MIN_DURATION_MINUTES,
                        ServiceDurationPolicy.MIN_BUFFER_MINUTES,
                        ServiceDurationPolicy.MIN_BUFFER_MINUTES
                );

        assertEquals(
                ServiceDurationPolicy.MIN_OCCUPIED_MINUTES,
                result
        );
    }

    @Test
    void shouldCalculateMaximumOccupiedDuration() {

        int result =
                ServiceDurationPolicy.totalOccupiedMinutes(
                        ServiceDurationPolicy.MAX_DURATION_MINUTES,
                        ServiceDurationPolicy.MAX_BUFFER_MINUTES,
                        ServiceDurationPolicy.MAX_BUFFER_MINUTES
                );

        assertEquals(
                ServiceDurationPolicy.MAX_OCCUPIED_MINUTES,
                result
        );
    }

    // =========================================================
    // MENSAGENS DE VALIDAÇÃO
    // =========================================================

    @Test
    void shouldProvideDurationValidationMessage() {

        assertEquals(
                "A duração deve estar entre 5 e 480 minutos.",
                ServiceDurationPolicy.durationValidationMessage()
        );
    }

    @Test
    void shouldProvideBeforeBufferValidationMessage() {

        assertEquals(
                "Buffer anterior deve estar entre 0 e 240 minutos.",
                ServiceDurationPolicy.bufferValidationMessage(
                        "Buffer anterior"
                )
        );
    }

    @Test
    void shouldProvideAfterBufferValidationMessage() {

        assertEquals(
                "Buffer posterior deve estar entre 0 e 240 minutos.",
                ServiceDurationPolicy.bufferValidationMessage(
                        "Buffer posterior"
                )
        );
    }

    @Test
    void shouldProvideSlotStepValidationMessage() {

        assertEquals(
                "O intervalo entre slots deve estar entre 5 e 120 minutos.",
                ServiceDurationPolicy.slotStepValidationMessage()
        );
    }
}
