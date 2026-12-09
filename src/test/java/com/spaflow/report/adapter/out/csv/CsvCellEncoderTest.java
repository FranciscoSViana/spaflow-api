package com.spaflow.report.adapter.out.csv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class CsvCellEncoderTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "=1+1",
            "+1+1",
            "-1+1",
            "@SUM(A1)",
            "   =1+1",
            "\t=1+1",
            "\r=1+1",
            "\n=1+1"
    })
    void shouldNeutralizeFormulaInjection(String value) {

        assertThat(CsvCellEncoder.text(value))
                .startsWith("\"'");
    }

    @Test
    void shouldEscapeDoubleQuotes() {

        assertThat(
                CsvCellEncoder.text("Spa \"Premium\"")
        ).isEqualTo("\"Spa \"\"Premium\"\"\"");
    }

    @Test
    void shouldPreserveSemicolonInsideQuotedField() {

        assertThat(
                CsvCellEncoder.text("Massagem;Relaxante")
        ).isEqualTo("\"Massagem;Relaxante\"");
    }

    @Test
    void shouldNormalizeLineBreaks() {

        assertThat(
                CsvCellEncoder.text("Linha 1\nLinha 2")
        ).isEqualTo("\"Linha 1 Linha 2\"");
    }

    @Test
    void shouldEncodeNullAsEmptyCell() {

        assertThat(
                CsvCellEncoder.text(null)
        ).isEqualTo("\"\"");
    }

    @Test
    void shouldPreservePortugueseCharacters() {

        assertThat(
                CsvCellEncoder.text("Massagem terapêutica")
        ).isEqualTo("\"Massagem terapêutica\"");
    }

    @Test
    void shouldFormatPositiveMonetaryAmount() {

        assertThat(
                CsvCellEncoder.decimal(
                        new BigDecimal("150.00")
                )
        ).isEqualTo("150,00");
    }

    @Test
    void shouldPreserveNegativeNumericAmount() {

        assertThat(
                CsvCellEncoder.decimal(
                        new BigDecimal("-25.00")
                )
        ).isEqualTo("-25,00");
    }

    @Test
    void shouldEncodeInteger() {

        assertThat(
                CsvCellEncoder.integer(60)
        ).isEqualTo("60");
    }
}
