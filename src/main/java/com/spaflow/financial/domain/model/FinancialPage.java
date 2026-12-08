package com.spaflow.financial.application.model;

import java.util.List;

public record FinancialPage<T>(
        List<T> content,
        int page,
        int size,
        boolean hasNext
) {

    public FinancialPage {

        content = List.copyOf(content);
    }

    public static <T> FinancialPage<T> from(
            List<T> rows,
            int page,
            int size
    ) {

        boolean hasNext = rows.size() > size;

        List<T> content = hasNext
                ? rows.subList(0, size)
                : rows;

        return new FinancialPage<>(
                content,
                page,
                size,
                hasNext
        );
    }
}
