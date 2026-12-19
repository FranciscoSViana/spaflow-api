package com.spaflow.financial.application;

import com.spaflow.financial.application.usecase.FinancialRequestFingerprint;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FinancialRequestFingerprintTest {

    @Test
    void shouldGenerateSha256Fingerprint() {

        String fingerprint =
                FinancialRequestFingerprint.calculate(
                        "PAYMENT",
                        "100.00",
                        "PIX"
                );

        assertThat(fingerprint)
                .matches("[0-9a-f]{64}");
    }

    @Test
    void shouldGenerateSameFingerprintForSameRequest() {

        String first =
                FinancialRequestFingerprint.calculate(
                        "PAYMENT",
                        "100.00",
                        "PIX"
                );

        String second =
                FinancialRequestFingerprint.calculate(
                        "PAYMENT",
                        "100.00",
                        "PIX"
                );

        assertThat(first).isEqualTo(second);
    }

    @Test
    void shouldGenerateDifferentFingerprintForDifferentAmount() {

        String first =
                FinancialRequestFingerprint.calculate(
                        "PAYMENT",
                        "100.00",
                        "PIX"
                );

        String second =
                FinancialRequestFingerprint.calculate(
                        "PAYMENT",
                        "101.00",
                        "PIX"
                );

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void shouldAvoidFieldConcatenationAmbiguity() {

        String first =
                FinancialRequestFingerprint.calculate(
                        "AB",
                        "C"
                );

        String second =
                FinancialRequestFingerprint.calculate(
                        "A",
                        "BC"
                );

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void shouldDistinguishNullFromEmptyValue() {

        String first =
                FinancialRequestFingerprint.calculate(
                        "PAYMENT",
                        null
                );

        String second =
                FinancialRequestFingerprint.calculate(
                        "PAYMENT",
                        ""
                );

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void shouldPreserveFieldOrder() {

        String first =
                FinancialRequestFingerprint.calculate(
                        "A",
                        "B"
                );

        String second =
                FinancialRequestFingerprint.calculate(
                        "B",
                        "A"
                );

        assertThat(first).isNotEqualTo(second);
    }
}
