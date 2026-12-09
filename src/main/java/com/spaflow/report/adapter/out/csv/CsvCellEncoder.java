package com.spaflow.report.adapter.out.csv;

import java.math.BigDecimal;
import java.util.Objects;

public final class CsvCellEncoder {

    private CsvCellEncoder() {
    }

    public static String text(String value) {

        if (value == null) {

            return "\"\"";
        }

        String normalized = value
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace('\t', ' ')
                .replace("\u0000", "");

        if (startsWithFormula(normalized)) {

            normalized = "'" + normalized;
        }

        return quote(normalized);
    }

    private static boolean startsWithFormula(
            String value
    ) {

        int offset = 0;

        while (offset < value.length()) {

            int codePoint = value.codePointAt(offset);

            if (isIgnorablePrefix(codePoint)) {

                offset += Character.charCount(codePoint);

                continue;
            }

            return isFormulaPrefix(codePoint);
        }

        return false;
    }

    private static boolean isIgnorablePrefix(
            int codePoint
    ) {

        return Character.isWhitespace(codePoint)
                || Character.isSpaceChar(codePoint)
                || Character.isISOControl(codePoint)
                || Character.getType(codePoint)
                == Character.FORMAT;
    }

    private static boolean isFormulaPrefix(
            int codePoint
    ) {

        return switch (codePoint) {

            case '=',
                 '+',
                 '-',
                 '@',
                 '\uFF1D',
                 '\uFF0B',
                 '\uFF0D',
                 '\uFF20',
                 '\u2212' -> true;

            default -> false;
        };
    }

    public static String decimal(BigDecimal value) {

        Objects.requireNonNull(value);

        return value.toPlainString().replace('.', ',');
    }

    public static String integer(long value) {

        return Long.toString(value);
    }

    private static String quote(String value) {

        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
