package com.spaflow.report.adapter.out.csv;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsvCellEncoderUnicodeSecurityTest {

    @Test
    void shouldProtectFormulaAfterNonBreakingSpace() {

        assertProtected("\u00A0=1+1");
    }

    @Test
    void shouldProtectFormulaAfterNarrowNonBreakingSpace() {

        assertProtected("\u202F=1+1");
    }

    @Test
    void shouldProtectFormulaAfterZeroWidthSpace() {

        assertProtected("\u200B=1+1");
    }

    @Test
    void shouldProtectFormulaAfterZeroWidthJoiner() {

        assertProtected("\u200D+1");
    }

    @Test
    void shouldProtectFormulaAfterByteOrderMark() {

        assertProtected("\uFEFF=1+1");
    }

    @Test
    void shouldProtectFormulaAfterDirectionMark() {

        assertProtected("\u200E@SUM(1;2)");
    }

    @Test
    void shouldProtectFormulaAfterControlCharacter() {

        assertProtected("\u0001=1+1");
    }

    @Test
    void shouldProtectFormulaAfterMixedPrefixes() {

        assertProtected(
                " \u00A0\u200B\uFEFF=1+1"
        );
    }

    @Test
    void shouldProtectFullwidthEquals() {

        assertProtected("\uFF1D1+1");
    }

    @Test
    void shouldProtectUnicodeMinus() {

        assertProtected("\u221210");
    }

    @Test
    void shouldPreserveNormalUnicodeText() {

        assertEquals(
                "\"Massagem terapêutica\"",
                CsvCellEncoder.text(
                        "Massagem terapêutica"
                )
        );
    }

    @Test
    void shouldPreserveUnicodeSpacesInNormalText() {

        assertEquals(
                "\"\u00A0Massagem\"",
                CsvCellEncoder.text(
                        "\u00A0Massagem"
                )
        );
    }

    @Test
    void shouldPreserveEmptyText() {

        assertEquals(
                "\"\"",
                CsvCellEncoder.text("")
        );
    }

    @Test
    void shouldPreserveNullText() {

        assertEquals(
                "\"\"",
                CsvCellEncoder.text(null)
        );
    }

    @Test
    void shouldPreserveNegativeFinancialAmount() {

        assertEquals(
                "-150,00",
                CsvCellEncoder.decimal(
                        new BigDecimal("-150.00")
                )
        );
    }

    @Test
    void shouldEscapeQuotesAndPreserveSemicolon() {

        assertEquals(
                "\"Serviço; \"\"Especial\"\"\"",
                CsvCellEncoder.text(
                        "Serviço; \"Especial\""
                )
        );
    }

    private static void assertProtected(String value) {

        String expected =
                "\"'"
                        + value.replace("\"", "\"\"")
                        + "\"";

        assertEquals(
                expected,
                CsvCellEncoder.text(value)
        );
    }
}
