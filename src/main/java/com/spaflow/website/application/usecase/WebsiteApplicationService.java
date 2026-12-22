package com.spaflow.website.application.usecase;

import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.website.application.port.in.WebsiteUseCase;
import com.spaflow.website.application.port.out.WebsiteRepositoryPort;
import com.spaflow.website.application.port.out.WebsiteRepositoryPort.EventAction;
import com.spaflow.website.application.port.out.WebsiteRepositoryPort.Site;
import com.spaflow.website.domain.model.WebsiteContent;
import com.spaflow.website.domain.model.WebsiteKey;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class WebsiteApplicationService
        implements WebsiteUseCase {

    private final WebsiteRepositoryPort repository;
    private final TenantRepositoryPort tenants;

    public WebsiteApplicationService(
            WebsiteRepositoryPort repository,
            TenantRepositoryPort tenants
    ) {

        this.repository = repository;
        this.tenants = tenants;
    }

    @Override
    @Transactional(readOnly = true)
    public EditorState getEditor(WebsiteKey key) {

        String name = requireSiteOwner(key);

        var site = repository.findSite(key, false);

        if (site.isEmpty()) {

            if (key.isPlatform()) {
                throw notFound();
            }

            // O GET não cria registros.
            return new EditorState(
                    key.value(),
                    0,
                    null,
                    null,
                    null,
                    WebsiteContent.defaultTenant(name)
            );
        }

        return editorState(site.get(), name);
    }

    @Override
    @Transactional
    public EditorState save(
            WebsiteKey key,
            long expectedRevision,
            WebsiteContent content,
            UUID actorId
    ) {

        String name = requireSiteOwner(key);

        requireActor(actorId);

        if (content == null) {
            throw new IllegalArgumentException(
                    "Conteúdo obrigatório."
            );
        }

        content.validateFor(key);

        repository.ensureSite(key);

        Site site = requireLockedSite(key);

        requireRevision(site, expectedRevision);

        int newVersion = nextVersion(site);

        repository.insertVersion(
                key,
                newVersion,
                content,
                actorId
        );

        repository.updateDraft(
                key,
                site.revision(),
                newVersion
        );

        repository.audit(
                key,
                site.revision() + 1,
                EventAction.SAVED,
                newVersion,
                null,
                actorId
        );

        return editorState(
                requireSite(key),
                name
        );
    }

    @Override
    @Transactional
    public EditorState publish(
            WebsiteKey key,
            long expectedRevision,
            UUID actorId
    ) {

        String name = requireSiteOwner(key);

        requireActor(actorId);

        Site site = requireLockedSite(key);

        requireRevision(site, expectedRevision);

        Integer draft = site.draftVersion();

        if (draft == null) {

            throw new WebsiteException(
                    FailureReason.INVALID_STATE,
                    "Salve o rascunho antes da publicação."
            );
        }

        // Repetição sem alteração adicional.
        if (Objects.equals(draft, site.publishedVersion())) {

            return editorState(site, name);
        }

        requireVersion(key, draft)
                .content()
                .validateFor(key);

        repository.updatePublication(
                key,
                site.revision(),
                draft
        );

        repository.audit(
                key,
                site.revision() + 1,
                EventAction.PUBLISHED,
                draft,
                null,
                actorId
        );

        return editorState(
                requireSite(key),
                name
        );
    }

    @Override
    @Transactional
    public EditorState unpublish(
            WebsiteKey key,
            long expectedRevision,
            UUID actorId
    ) {

        String name = requireSiteOwner(key);

        requireActor(actorId);

        Site site = requireLockedSite(key);

        requireRevision(site, expectedRevision);

        if (site.publishedVersion() == null) {
            return editorState(site, name);
        }

        repository.updatePublication(
                key,
                site.revision(),
                null
        );

        repository.audit(
                key,
                site.revision() + 1,
                EventAction.UNPUBLISHED,
                site.publishedVersion(),
                null,
                actorId
        );

        return editorState(
                requireSite(key),
                name
        );
    }

    @Override
    @Transactional
    public EditorState restore(
            WebsiteKey key,
            long expectedRevision,
            int sourceVersion,
            UUID actorId
    ) {

        String name = requireSiteOwner(key);

        requireActor(actorId);

        Site site = requireLockedSite(key);

        requireRevision(site, expectedRevision);

        WebsiteContent previous =
                requireVersion(
                        key,
                        sourceVersion
                ).content();

        previous.validateFor(key);

        int newVersion = nextVersion(site);

        // Restauração cria uma nova versão.
        // Não modifica nem sobrescreve a versão anterior.

        repository.insertVersion(
                key,
                newVersion,
                previous,
                actorId
        );

        repository.updateDraft(
                key,
                site.revision(),
                newVersion
        );

        repository.audit(
                key,
                site.revision() + 1,
                EventAction.RESTORED,
                newVersion,
                sourceVersion,
                actorId
        );

        return editorState(
                requireSite(key),
                name
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<VersionSummary> history(
            WebsiteKey key,
            int page,
            int size
    ) {

        requireSiteOwner(key);

        validatePage(page, size);

        return repository.history(
                key,
                (long) page * size,
                size
        );
    }

    @Override
    @Transactional(readOnly = true)
    public VersionDetails getVersion(
            WebsiteKey key,
            int version
    ) {

        requireSiteOwner(key);

        return requireVersion(key, version);
    }

    @Override
    @Transactional(readOnly = true)
    public PublicPage publicPlatform() {

        return repository.publicPlatform()
                .orElseThrow(this::notFound);
    }

    @Override
    @Transactional(readOnly = true)
    public PublicPage publicTenant(String slug) {

        if (slug == null
                || slug.length() > 100
                || !slug.matches(
                "[a-z0-9]++(?:-[a-z0-9]++)*+"
        )) {

            throw notFound();
        }

        return repository.publicTenant(slug)
                .orElseThrow(this::notFound);
    }

    @Override
    @Transactional(readOnly = true)
    public DirectoryPage directory(
            String search,
            EstablishmentSegment segment,
            int page,
            int size
    ) {

        validatePage(page, size);

        String normalized = search == null
                ? ""
                : search.trim();

        if (normalized.length() > 100) {

            throw new IllegalArgumentException(
                    "Busca muito longa."
            );
        }

        List<DirectoryItem> items =
                repository.directory(
                        normalized,
                        segment,
                        (long) page * size,
                        size + 1
                );

        boolean hasNext = items.size() > size;

        return new DirectoryPage(
                List.copyOf(
                        items.subList(
                                0,
                                Math.min(size, items.size())
                        )
                ),
                page,
                size,
                hasNext
        );
    }

    private String requireSiteOwner(WebsiteKey key) {

        Objects.requireNonNull(key);

        if (key.isPlatform()) {
            return "SpaFlow";
        }

        var tenant = tenants.findById(key.tenantId())
                .orElseThrow(this::notFound);

        if (!tenant.canOperate()) {

            throw new WebsiteException(
                    FailureReason.INVALID_STATE,
                    "Estabelecimento indisponível."
            );
        }

        return tenant.getName();
    }

    private Site requireLockedSite(WebsiteKey key) {

        return repository.findSite(key, true)
                .orElseThrow(this::notFound);
    }

    private Site requireSite(WebsiteKey key) {

        return repository.findSite(key, false)
                .orElseThrow(this::notFound);
    }

    private VersionDetails requireVersion(
            WebsiteKey key,
            int version
    ) {

        if (version < 1) {
            throw notFound();
        }

        return repository.findVersion(key, version)
                .orElseThrow(this::notFound);
    }

    private EditorState editorState(
            Site site,
            String defaultName
    ) {

        WebsiteContent content =
                site.draftVersion() == null
                        ? WebsiteContent.defaultTenant(defaultName)
                        : requireVersion(
                        site.key(),
                        site.draftVersion()
                ).content();

        return new EditorState(
                site.key().value(),
                site.revision(),
                site.draftVersion(),
                site.publishedVersion(),
                site.publishedAt(),
                content
        );
    }

    private void requireRevision(
            Site site,
            long expectedRevision
    ) {

        if (expectedRevision < 0
                || site.revision() != expectedRevision) {

            throw new WebsiteException(
                    FailureReason.REVISION_CONFLICT,
                    "A página foi alterada. Atualize antes de salvar."
            );
        }
    }

    private static int nextVersion(Site site) {

        return Math.addExact(
                site.draftVersion() == null
                        ? 0
                        : site.draftVersion(),
                1
        );
    }

    private static void requireActor(UUID actorId) {

        if (actorId == null) {

            throw new IllegalArgumentException(
                    "Responsável pela alteração obrigatório."
            );
        }
    }

    private static void validatePage(
            int page,
            int size
    ) {

        if (page < 0
                || page > 10000
                || size < 1
                || size > 100) {

            throw new IllegalArgumentException(
                    "Paginação inválida."
            );
        }
    }

    private WebsiteException notFound() {

        return new WebsiteException(
                FailureReason.NOT_FOUND,
                "Página ou versão não disponível."
        );
    }
}
