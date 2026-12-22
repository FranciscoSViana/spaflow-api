package com.spaflow.website.adapter.out.persistence;

import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.website.application.port.in.WebsiteUseCase.DirectoryItem;
import com.spaflow.website.application.port.in.WebsiteUseCase.PublicPage;
import com.spaflow.website.application.port.in.WebsiteUseCase.VersionDetails;
import com.spaflow.website.application.port.in.WebsiteUseCase.VersionSummary;
import com.spaflow.website.application.port.out.WebsiteRepositoryPort;
import com.spaflow.website.domain.model.WebsiteContent;
import com.spaflow.website.domain.model.WebsiteKey;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcWebsiteRepository
        implements WebsiteRepositoryPort {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcWebsiteRepository(
            JdbcTemplate jdbc,
            ObjectMapper mapper
    ) {

        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public void ensureSite(WebsiteKey key) {

        jdbc.update(
                """
                        INSERT INTO public.website_sites (
                            site_key,
                            tenant_id
                        )
                        VALUES (?, ?)
                        ON CONFLICT (site_key) DO NOTHING
                        """,
                key.value(),
                key.tenantId()
        );
    }

    @Override
    public Optional<Site> findSite(
            WebsiteKey key,
            boolean forUpdate
    ) {

        String sql = """
                SELECT site_key,
                       revision,
                       draft_version,
                       published_version,
                       published_at
                FROM public.website_sites
                WHERE site_key = ?
                """;

        if (forUpdate) {
            sql += " FOR UPDATE";
        }

        return jdbc.query(
                sql,
                (rs, row) -> new Site(
                        WebsiteKey.parse(
                                rs.getString("site_key")
                        ),
                        rs.getLong("revision"),
                        rs.getObject(
                                "draft_version",
                                Integer.class
                        ),
                        rs.getObject(
                                "published_version",
                                Integer.class
                        ),
                        instant(rs, "published_at")
                ),
                key.value()
        ).stream().findFirst();
    }

    @Override
    public void insertVersion(
            WebsiteKey key,
            int version,
            WebsiteContent content,
            UUID actorId
    ) {

        String json = mapper.writeValueAsString(content);

        if (json.getBytes(StandardCharsets.UTF_8).length > 120000) {

            throw new IllegalArgumentException(
                    "Conteúdo da página excede o tamanho permitido."
            );
        }

        requireOne(jdbc.update(
                """
                        INSERT INTO public.website_versions (
                            site_key,
                            version,
                            content,
                            created_by_user_id
                        )
                        VALUES (?, ?, CAST(? AS jsonb), ?)
                        """,
                key.value(),
                version,
                json,
                actorId
        ));
    }

    @Override
    public Optional<VersionDetails> findVersion(
            WebsiteKey key,
            int version
    ) {

        return jdbc.query(
                """
                        SELECT version,
                               content::text AS content,
                               created_by_user_id,
                               created_at
                        FROM public.website_versions
                        WHERE site_key = ?
                          AND version = ?
                        """,
                (rs, row) -> new VersionDetails(
                        rs.getInt("version"),
                        rs.getObject(
                                "created_by_user_id",
                                UUID.class
                        ),
                        instant(rs, "created_at"),
                        readContent(rs.getString("content"))
                ),
                key.value(),
                version
        ).stream().findFirst();
    }

    @Override
    public List<VersionSummary> history(
            WebsiteKey key,
            long offset,
            int size
    ) {

        return jdbc.query(
                """
                        SELECT version,
                               created_by_user_id,
                               created_at
                        FROM public.website_versions
                        WHERE site_key = ?
                        ORDER BY version DESC
                        LIMIT ? OFFSET ?
                        """,
                (rs, row) -> new VersionSummary(
                        rs.getInt("version"),
                        rs.getObject(
                                "created_by_user_id",
                                UUID.class
                        ),
                        instant(rs, "created_at")
                ),
                key.value(),
                size,
                offset
        );
    }

    @Override
    public void updateDraft(
            WebsiteKey key,
            long revision,
            int version
    ) {

        requireOne(jdbc.update(
                """
                        UPDATE public.website_sites
                        SET draft_version = ?,
                            revision = revision + 1,
                            updated_at = clock_timestamp()
                        WHERE site_key = ?
                          AND revision = ?
                        """,
                version,
                key.value(),
                revision
        ));
    }

    @Override
    public void updatePublication(
            WebsiteKey key,
            long revision,
            Integer version
    ) {

        requireOne(jdbc.update(
                """
                        UPDATE public.website_sites
                        SET published_version = ?,
                            published_at = CASE
                                WHEN CAST(? AS INTEGER) IS NULL
                                    THEN NULL
                                ELSE clock_timestamp()
                            END,
                            revision = revision + 1,
                            updated_at = clock_timestamp()
                        WHERE site_key = ?
                          AND revision = ?
                        """,
                version,
                version,
                key.value(),
                revision
        ));
    }

    @Override
    public void audit(
            WebsiteKey key,
            long revision,
            EventAction action,
            int version,
            Integer sourceVersion,
            UUID actorId
    ) {

        requireOne(jdbc.update(
                """
                        INSERT INTO public.website_events (
                            site_key,
                            revision,
                            action,
                            version,
                            source_version,
                            actor_user_id
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                key.value(),
                revision,
                action.name(),
                version,
                sourceVersion,
                actorId
        ));
    }

    @Override
    public Optional<PublicPage> publicPlatform() {

        return jdbc.query(
                """
                        SELECT 'platform' AS slug,
                               v.version,
                               s.published_at,
                               FALSE AS booking_enabled,
                               v.content::text AS content
                        FROM public.website_sites s
                        JOIN public.website_versions v
                          ON v.site_key = s.site_key
                         AND v.version = s.published_version
                        WHERE s.site_key = 'platform'
                        """,
                publicPageMapper()
        ).stream().findFirst();
    }

    @Override
    public Optional<PublicPage> publicTenant(String slug) {

        return jdbc.query(
                """
                        SELECT t.slug,
                               v.version,
                               s.published_at,
                               COALESCE(
                                   ts.public_booking_enabled,
                                   FALSE
                               ) AS booking_enabled,
                               v.content::text AS content
                        FROM public.tenants t
                        JOIN public.website_sites s
                          ON s.tenant_id = t.id
                        JOIN public.website_versions v
                          ON v.site_key = s.site_key
                         AND v.version = s.published_version
                        LEFT JOIN public.tenant_settings ts
                          ON ts.tenant_id = t.id
                        WHERE t.slug = ?
                          AND t.status IN ('ACTIVE', 'TRIAL')
                        """,
                publicPageMapper(),
                slug
        ).stream().findFirst();
    }

    @Override
    public List<DirectoryItem> directory(
            String search,
            EstablishmentSegment segment,
            long offset,
            int limit
    ) {

        String requestedSegment = segment == null
                ? ""
                : segment.name();

        return jdbc.query(
                """
                        SELECT t.slug,
                               v.content ->> 'name' AS name,
                               v.content ->> 'tagline' AS tagline,
                               v.content ->> 'logoUrl' AS logo_url,
                               v.content -> 'hero' ->> 'imageUrl' AS image_url,
                               v.content ->> 'city' AS city,
                               v.content ->> 'state' AS state,
                               v.content ->> 'segment' AS segment,
                               COALESCE(
                                   ts.public_booking_enabled,
                                   FALSE
                               ) AS booking_enabled
                        FROM public.tenants t
                        JOIN public.website_sites s
                          ON s.tenant_id = t.id
                        JOIN public.website_versions v
                          ON v.site_key = s.site_key
                         AND v.version = s.published_version
                        LEFT JOIN public.tenant_settings ts
                          ON ts.tenant_id = t.id
                        WHERE t.status IN ('ACTIVE', 'TRIAL')
                          AND v.content ->> 'listed' = 'true'
                          AND (
                              ? = ''
                              OR v.content ->> 'segment' = ?
                          )
                          AND position(
                              lower(?) IN lower(
                                  concat_ws(
                                      ' ',
                                      v.content ->> 'name',
                                      v.content ->> 'city',
                                      v.content ->> 'state'
                                  )
                              )
                          ) > 0
                        ORDER BY lower(v.content ->> 'name'), t.slug
                        LIMIT ? OFFSET ?
                        """,
                (rs, row) -> new DirectoryItem(
                        rs.getString("slug"),
                        rs.getString("name"),
                        rs.getString("tagline"),
                        rs.getString("logo_url"),
                        rs.getString("image_url"),
                        rs.getString("city"),
                        rs.getString("state"),
                        EstablishmentSegment.valueOf(
                                rs.getString("segment")
                        ),
                        rs.getBoolean("booking_enabled")
                ),
                requestedSegment,
                requestedSegment,
                search,
                limit,
                offset
        );
    }

    private RowMapper<PublicPage> publicPageMapper() {

        return (rs, row) -> new PublicPage(
                rs.getString("slug"),
                rs.getInt("version"),
                instant(rs, "published_at"),
                rs.getBoolean("booking_enabled"),
                readContent(
                        rs.getString("content")
                ).publicView()
        );
    }

    private WebsiteContent readContent(String json) {

        try {

            return mapper.readValue(
                    json,
                    WebsiteContent.class
            );

        } catch (RuntimeException exception) {

            throw new IllegalStateException(
                    "Não foi possível ler o conteúdo da página."
            );
        }
    }

    private static Instant instant(
            ResultSet rs,
            String field
    ) throws SQLException {

        Timestamp value = rs.getTimestamp(field);

        return value == null
                ? null
                : value.toInstant();
    }

    private static void requireOne(int rows) {

        if (rows != 1) {

            throw new IllegalStateException(
                    "Não foi possível persistir a alteração."
            );
        }
    }
}
