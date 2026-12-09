package com.spaflow.report.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ReportPage<T>(
        ReportPeriod period,
        String timezone,
        Instant generatedAt,
        int page,
        int size,
        long totalElements,
        long totalPages,
        boolean hasNext,
        List<T> items
) {

    public ReportPage {

        Objects.requireNonNull(period);
        Objects.requireNonNull(timezone);
        Objects.requireNonNull(generatedAt);

        items = List.copyOf(items);

        if (page < 0
                || size < 1
                || totalElements < 0
                || totalPages < 0
                || items.size() > size
                || items.size() > totalElements) {

            throw new IllegalArgumentException(
                    "Resultado paginado inválido."
            );
        }
    }

    public static <T> ReportPage<T> of(
            ReportPeriod period,
            String timezone,
            Instant generatedAt,
            ReportPagination pagination,
            long totalElements,
            List<T> items
    ) {

        long totalPages = totalElements / pagination.size();

        if (totalElements % pagination.size() != 0) {

            totalPages++;
        }

        return new ReportPage<>(
                period,
                timezone,
                generatedAt,
                pagination.page(),
                pagination.size(),
                totalElements,
                totalPages,
                (long) pagination.page() + 1 < totalPages,
                items
        );
    }
}
