package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.application.port.out.PlatformMonitoringQueryPort;
import com.spaflow.access.domain.model.PlatformAuditEvent;
import com.spaflow.access.domain.model.PlatformAuditPage;
import com.spaflow.access.domain.model.PlatformAuditQuery;
import com.spaflow.access.domain.model.PlatformTenantSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcPlatformMonitoringQueryAdapter
        implements PlatformMonitoringQueryPort {

    private static final String TENANT_SUMMARY_SQL = """
            SELECT
                COUNT(*) FILTER (
                    WHERE status = 'TRIAL'
                ) AS trial,
                COUNT(*) FILTER (
                    WHERE status = 'ACTIVE'
                ) AS active,
                COUNT(*) FILTER (
                    WHERE status = 'SUSPENDED'
                ) AS suspended,
                COUNT(*) FILTER (
                    WHERE status = 'CANCELLED'
                ) AS cancelled
            FROM tenants
            """;

    private static final String ACCESS_EVENTS_SQL = """
            SELECT
                id,
                'ACCESS'::text AS source,
                actor_user_id,
                target_user_id,
                tenant_id,
                action::text AS action,
                NULL::text AS outcome,
                created_at
            FROM access_audit_events
            WHERE created_at >= :from
              AND created_at < :to
            """;

    private static final String SECURITY_EVENTS_SQL = """
            SELECT
                id,
                'SECURITY'::text AS source,
                user_id AS actor_user_id,
                NULL::uuid AS target_user_id,
                tenant_id,
                event_type::text AS action,
                outcome::text AS outcome,
                created_at
            FROM security_audit_events
            WHERE created_at >= :from
              AND created_at < :to
            """;

    private final JdbcTemplate jdbc;

    private final NamedParameterJdbcTemplate namedJdbc;

    public JdbcPlatformMonitoringQueryAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;

        this.namedJdbc =
                new NamedParameterJdbcTemplate(jdbc);
    }

    @Override
    public PlatformTenantSummary summarizeTenants() {

        return Objects.requireNonNull(
                jdbc.queryForObject(
                        TENANT_SUMMARY_SQL,
                        (rs, rowNum) ->
                                new PlatformTenantSummary(
                                        rs.getLong("trial"),
                                        rs.getLong("active"),
                                        rs.getLong("suspended"),
                                        rs.getLong("cancelled")
                                )
                )
        );
    }

    @Override
    public PlatformAuditPage findAuditEvents(
            PlatformAuditQuery query
    ) {

        Objects.requireNonNull(query);

        MapSqlParameterSource parameters =
                new MapSqlParameterSource()
                        .addValue(
                                "from",
                                OffsetDateTime.ofInstant(
                                        query.from(),
                                        ZoneOffset.UTC
                                )
                        )
                        .addValue(
                                "to",
                                OffsetDateTime.ofInstant(
                                        query.to(),
                                        ZoneOffset.UTC
                                )
                        );

        String sourceSql = switch (
                query.source() == null
                        ? "ALL"
                        : query.source().name()
                ) {

            case "ACCESS" -> ACCESS_EVENTS_SQL;

            case "SECURITY" -> SECURITY_EVENTS_SQL;

            default -> ACCESS_EVENTS_SQL
                    + "\nUNION ALL\n"
                    + SECURITY_EVENTS_SQL;
        };

        StringBuilder filteredSql =
                new StringBuilder()
                        .append(" FROM (")
                        .append(sourceSql)
                        .append(") events WHERE 1 = 1 ");

        if (query.tenantId() != null) {

            filteredSql.append(
                    " AND tenant_id = :tenantId "
            );

            parameters.addValue(
                    "tenantId",
                    query.tenantId()
            );
        }

        if (query.actorUserId() != null) {

            filteredSql.append(
                    " AND actor_user_id = :actorUserId "
            );

            parameters.addValue(
                    "actorUserId",
                    query.actorUserId()
            );
        }

        if (query.action() != null) {

            filteredSql.append(
                    " AND action = :action "
            );

            parameters.addValue(
                    "action",
                    query.action()
            );
        }

        long totalElements = Objects.requireNonNull(
                namedJdbc.queryForObject(
                        "SELECT COUNT(*) " + filteredSql,
                        parameters,
                        Long.class
                )
        );

        if (totalElements == 0
                || query.offset() >= totalElements) {

            return new PlatformAuditPage(
                    List.of(),
                    query.page(),
                    query.size(),
                    totalElements
            );
        }

        parameters
                .addValue("limit", query.size())
                .addValue("offset", query.offset());

        String pageSql = """
                SELECT
                    id,
                    source,
                    actor_user_id,
                    target_user_id,
                    tenant_id,
                    action,
                    outcome,
                    created_at
                """
                + filteredSql
                + """
                ORDER BY created_at DESC,
                         source ASC,
                         id DESC
                LIMIT :limit
                OFFSET :offset
                """;

        List<PlatformAuditEvent> content =
                namedJdbc.query(
                        pageSql,
                        parameters,
                        this::mapEvent
                );

        return new PlatformAuditPage(
                content,
                query.page(),
                query.size(),
                totalElements
        );
    }

    private PlatformAuditEvent mapEvent(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new PlatformAuditEvent(

                rs.getObject(
                        "id",
                        UUID.class
                ),

                PlatformAuditEvent.Source.valueOf(
                        rs.getString("source")
                ),

                rs.getObject(
                        "actor_user_id",
                        UUID.class
                ),

                rs.getObject(
                        "target_user_id",
                        UUID.class
                ),

                rs.getObject(
                        "tenant_id",
                        UUID.class
                ),

                rs.getString("action"),

                rs.getString("outcome"),

                rs.getObject(
                        "created_at",
                        OffsetDateTime.class
                ).toInstant()
        );
    }
}
