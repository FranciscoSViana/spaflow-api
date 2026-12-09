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

        String inspected = normalized.stripLeading();

        if (!inspected.isEmpty()) {

            char first = inspected.charAt(0);

            if (first == '='
                    || first == '+'
                    || first == '-'
                    || first == '@'
                    || first == '\uFF1D'
                    || first == '\uFF0B'
                    || first == '\uFF0D'
                    || first == '\uFF20') {

                normalized = "'" + normalized;
            }
        }

        return quote(normalized);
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
