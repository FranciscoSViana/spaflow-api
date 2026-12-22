package com.spaflow.website.application.port.in;

import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.website.domain.model.WebsiteContent;
import com.spaflow.website.domain.model.WebsiteKey;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface WebsiteUseCase {

    EditorState getEditor(WebsiteKey key);

    EditorState save(
            WebsiteKey key,
            long expectedRevision,
            WebsiteContent content,
            UUID actorId
    );

    EditorState publish(
            WebsiteKey key,
            long expectedRevision,
            UUID actorId
    );

    EditorState unpublish(
            WebsiteKey key,
            long expectedRevision,
            UUID actorId
    );

    EditorState restore(
            WebsiteKey key,
            long expectedRevision,
            int sourceVersion,
            UUID actorId
    );

    List<VersionSummary> history(
            WebsiteKey key,
            int page,
            int size
    );

    VersionDetails getVersion(
            WebsiteKey key,
            int version
    );

    PublicPage publicPlatform();

    PublicPage publicTenant(String slug);

    DirectoryPage directory(
            String search,
            EstablishmentSegment segment,
            int page,
            int size
    );

    record EditorState(
            String siteKey,
            long revision,
            Integer draftVersion,
            Integer publishedVersion,
            Instant publishedAt,
            WebsiteContent content
    ) {
    }

    record VersionSummary(
            int version,
            UUID createdByUserId,
            Instant createdAt
    ) {
    }

    record VersionDetails(
            int version,
            UUID createdByUserId,
            Instant createdAt,
            WebsiteContent content
    ) {
    }

    record PublicPage(
            String slug,
            int version,
            Instant publishedAt,
            boolean bookingEnabled,
            WebsiteContent content
    ) {
    }

    record DirectoryItem(
            String slug,
            String name,
            String tagline,
            String logoUrl,
            String imageUrl,
            String city,
            String state,
            EstablishmentSegment segment,
            boolean bookingEnabled
    ) {
    }

    record DirectoryPage(
            List<DirectoryItem> content,
            int page,
            int size,
            boolean hasNext
    ) {
    }

    enum FailureReason {
        NOT_FOUND,
        REVISION_CONFLICT,
        INVALID_STATE
    }

    final class WebsiteException extends RuntimeException {

        private final FailureReason reason;

        public WebsiteException(
                FailureReason reason,
                String message
        ) {

            super(message);
            this.reason = reason;
        }

        public FailureReason reason() {
            return reason;
        }
    }
}
