package com.spaflow.notification.application.model;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

public record NotificationPage<T>(

        List<T> content,

        int page,

        int size,

        boolean hasNext

) {

    public NotificationPage {

        Objects.requireNonNull(content);

        validate(page, size);

        content = List.copyOf(content);

        if (content.size() > size) {

            throw new IllegalArgumentException(
                    "Invalid notification page content size"
            );
        }

        if (hasNext && content.size() != size) {

            throw new IllegalArgumentException(
                    "Invalid notification page continuation"
            );
        }
    }

    public static <T> NotificationPage<T> from(
            List<T> records,
            int page,
            int size
    ) {

        Objects.requireNonNull(records);

        validate(page, size);

        if (records.size() > size + 1) {

            throw new IllegalArgumentException(
                    "Invalid notification query result size"
            );
        }

        boolean hasNext = records.size() > size;

        List<T> content = hasNext
                ? records.subList(0, size)
                : records;

        return new NotificationPage<>(
                content,
                page,
                size,
                hasNext
        );
    }

    public static long offset(int page, int size) {

        validate(page, size);

        return (long) page * size;
    }

    public static int limit(int page, int size) {

        validate(page, size);

        return size + 1;
    }

    public <R> NotificationPage<R> map(
            Function<? super T, ? extends R> mapper
    ) {

        Objects.requireNonNull(mapper);

        List<R> mapped = content.stream()
                .<R>map(mapper)
                .toList();

        return new NotificationPage<>(
                mapped,
                page,
                size,
                hasNext
        );
    }

    private static void validate(
            int page,
            int size
    ) {

        if (page < 0
                || size < 1
                || size > 100
                || (long) page * size > 100000) {

            throw new IllegalArgumentException(
                    "Invalid notification pagination"
            );
        }
    }
}
