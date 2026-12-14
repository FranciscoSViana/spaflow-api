package com.spaflow.access.domain.model;

import java.util.List;
import java.util.Objects;

public record PlatformAuditPage(
        List<PlatformAuditEvent> content,
        int page,
        int size,
        long totalElements
) {

    public PlatformAuditPage {

        content = List.copyOf(
                Objects.requireNonNull(content)
        );

        if (page < 0
                || size < 1
                || totalElements < 0
                || content.size() > size
                || content.size() > totalElements) {

            throw new IllegalArgumentException(
                    "Invalid audit page."
            );
        }
    }

    public long totalPages() {

        return totalElements == 0
                ? 0
                : 1 + ((totalElements - 1) / size);
    }
}
