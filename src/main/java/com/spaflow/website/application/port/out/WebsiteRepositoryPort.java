package com.spaflow.website.application.port.out;

import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.website.application.port.in.WebsiteUseCase.DirectoryItem;
import com.spaflow.website.application.port.in.WebsiteUseCase.PublicPage;
import com.spaflow.website.application.port.in.WebsiteUseCase.VersionDetails;
import com.spaflow.website.application.port.in.WebsiteUseCase.VersionSummary;
import com.spaflow.website.domain.model.WebsiteContent;
import com.spaflow.website.domain.model.WebsiteKey;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebsiteRepositoryPort {

    void ensureSite(WebsiteKey key);

    Optional<Site> findSite(
            WebsiteKey key,
            boolean forUpdate
    );

    void insertVersion(
            WebsiteKey key,
            int version,
            WebsiteContent content,
            UUID actorId
    );

    Optional<VersionDetails> findVersion(
            WebsiteKey key,
            int version
    );

    List<VersionSummary> history(
            WebsiteKey key,
            long offset,
            int size
    );

    void updateDraft(
            WebsiteKey key,
            long revision,
            int version
    );

    void updatePublication(
            WebsiteKey key,
            long revision,
            Integer version
    );

    void audit(
            WebsiteKey key,
            long revision,
            EventAction action,
            int version,
            Integer sourceVersion,
            UUID actorId
    );

    Optional<PublicPage> publicPlatform();

    Optional<PublicPage> publicTenant(String slug);

    List<DirectoryItem> directory(
            String search,
            EstablishmentSegment segment,
            long offset,
            int limit
    );

    record Site(
            WebsiteKey key,
            long revision,
            Integer draftVersion,
            Integer publishedVersion,
            Instant publishedAt
    ) {
    }

    enum EventAction {
        SAVED,
        PUBLISHED,
        UNPUBLISHED,
        RESTORED
    }
}
