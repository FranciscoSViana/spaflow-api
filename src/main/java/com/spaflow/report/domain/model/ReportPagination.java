package com.spaflow.report.domain.model;

public record ReportPagination(
        int page,
        int size
) {

    public static final int DEFAULT_SIZE = 50;

    public static final int MAX_SIZE = 200;

    public static final long MAX_OFFSET = 100_000;

    public ReportPagination {

        if (page < 0 || size < 1 || size > MAX_SIZE) {

            throw new IllegalArgumentException(
                    "Paginação inválida."
            );
        }

        if ((long) page * size > MAX_OFFSET) {

            throw new IllegalArgumentException(
                    "Limite de paginação excedido."
            );
        }
    }

    public long offset() {

        return (long) page * size;
    }
}
