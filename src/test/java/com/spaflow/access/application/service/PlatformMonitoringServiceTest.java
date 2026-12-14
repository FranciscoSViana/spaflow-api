package com.spaflow.access.application.service;

import com.spaflow.access.application.port.out.AccessQueryAuthorizationPort;
import com.spaflow.access.application.port.out.PlatformMonitoringQueryPort;
import com.spaflow.access.domain.model.PlatformAuditEvent;
import com.spaflow.access.domain.model.PlatformAuditPage;
import com.spaflow.access.domain.model.PlatformAuditQuery;
import com.spaflow.access.domain.model.PlatformTenantSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlatformMonitoringServiceTest {

    private static final Instant FROM =
            Instant.parse("2026-12-01T00:00:00Z");

    private static final Instant TO =
            Instant.parse("2026-12-15T00:00:00Z");

    private AccessQueryAuthorizationPort authorization;

    private PlatformMonitoringQueryPort queries;

    private Authentication authentication;

    private PlatformMonitoringService service;

    @BeforeEach
    void setUp() {

        authorization =
                mock(AccessQueryAuthorizationPort.class);

        queries =
                mock(PlatformMonitoringQueryPort.class);

        authentication =
                mock(Authentication.class);

        service = new PlatformMonitoringService(
                authorization,
                queries
        );
    }

    @Test
    void shouldSummarizeTenantsAfterAuthorization() {

        var summary =
                new PlatformTenantSummary(2, 8, 1, 3);

        when(queries.summarizeTenants())
                .thenReturn(summary);

        assertEquals(
                summary,
                service.summarizeTenants(authentication)
        );

        assertEquals(14, summary.total());

        var order = inOrder(authorization, queries);

        order.verify(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.tenants.read"
                );

        order.verify(queries).summarizeTenants();
    }

    @Test
    void shouldRejectUnauthorizedTenantSummary() {

        doThrow(new AccessDeniedException("Denied"))
                .when(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.tenants.read"
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.summarizeTenants(authentication)
        );

        verifyNoInteractions(queries);
    }

    @Test
    void shouldFindAuditEventsAfterAuthorization() {

        var query = validQuery();

        var result = new PlatformAuditPage(
                List.of(),
                0,
                20,
                0
        );

        when(queries.findAuditEvents(query))
                .thenReturn(result);

        assertEquals(
                result,
                service.findAuditEvents(
                        authentication,
                        query
                )
        );

        var order = inOrder(authorization, queries);

        order.verify(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.audit.read"
                );

        order.verify(queries).findAuditEvents(query);
    }

    @Test
    void shouldRejectUnauthorizedAuditQuery() {

        doThrow(new AccessDeniedException("Denied"))
                .when(authorization)
                .requirePlatformOwner(
                        authentication,
                        "platform.audit.read"
                );

        assertThrows(
                AccessDeniedException.class,
                () -> service.findAuditEvents(
                        authentication,
                        validQuery()
                )
        );

        verifyNoInteractions(queries);
    }

    @Test
    void shouldRejectNullAuditQuery() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findAuditEvents(
                        authentication,
                        null
                )
        );

        verifyNoInteractions(queries);
    }

    @Test
    void shouldAllowEmptyTenantSummary() {

        assertEquals(
                0,
                new PlatformTenantSummary(
                        0, 0, 0, 0
                ).total()
        );
    }

    @Test
    void shouldRejectNegativeTenantCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new PlatformTenantSummary(
                        -1, 0, 0, 0
                )
        );
    }

    @Test
    void shouldRejectMissingPeriodStart() {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        null, TO, null, 0, 20
                )
        );
    }

    @Test
    void shouldRejectMissingPeriodEnd() {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        FROM, null, null, 0, 20
                )
        );
    }

    @Test
    void shouldRejectReversedPeriod() {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        TO, FROM, null, 0, 20
                )
        );
    }

    @Test
    void shouldRejectEmptyPeriod() {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        FROM, FROM, null, 0, 20
                )
        );
    }

    @Test
    void shouldAllowMaximumPeriod() {

        assertDoesNotThrow(
                () -> query(
                        FROM,
                        FROM.plus(90, ChronoUnit.DAYS),
                        null,
                        0,
                        20
                )
        );
    }

    @Test
    void shouldRejectPeriodAboveMaximum() {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        FROM,
                        FROM.plus(91, ChronoUnit.DAYS),
                        null,
                        0,
                        20
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 10001, Integer.MAX_VALUE})
    void shouldRejectInvalidPage(int page) {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        FROM, TO, null, page, 20
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 101, Integer.MAX_VALUE})
    void shouldRejectInvalidPageSize(int size) {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        FROM, TO, null, 0, size
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "LOGIN SUCCESS",
            "login_success",
            "LOGIN;DROP TABLE",
            "LOGIN'"
    })
    void shouldRejectInvalidAction(String action) {

        assertThrows(
                IllegalArgumentException.class,
                () -> query(
                        FROM, TO, action, 0, 20
                )
        );
    }

    @Test
    void shouldAllowValidAction() {

        assertDoesNotThrow(
                () -> query(
                        FROM,
                        TO,
                        "SUPPORT_GRANT_REVOKED",
                        0,
                        20
                )
        );
    }

    @Test
    void shouldCalculateOffset() {

        assertEquals(
                60,
                query(
                        FROM, TO, null, 3, 20
                ).offset()
        );
    }

    @Test
    void shouldCalculateTotalPages() {

        var page = new PlatformAuditPage(
                List.of(),
                0,
                20,
                41
        );

        assertEquals(3, page.totalPages());
    }

    @Test
    void shouldReturnZeroPagesForEmptyResult() {

        var page = new PlatformAuditPage(
                List.of(),
                0,
                20,
                0
        );

        assertEquals(0, page.totalPages());
    }

    @Test
    void shouldPreserveHistoricalEventsWithoutActor() {

        var event = new PlatformAuditEvent(
                UUID.randomUUID(),
                PlatformAuditEvent.Source.ACCESS,
                null,
                null,
                null,
                "SUPPORT_GRANT_REVOKED_BY_MIGRATION",
                null,
                FROM
        );

        assertNull(event.actorUserId());

        assertNull(event.outcome());
    }

    @Test
    void shouldAllowSecurityFailureEvent() {

        var event = new PlatformAuditEvent(
                UUID.randomUUID(),
                PlatformAuditEvent.Source.SECURITY,
                null,
                null,
                null,
                "LOGIN",
                "FAILURE",
                FROM
        );

        assertEquals(
                "FAILURE",
                event.outcome()
        );
    }

    @Test
    void shouldRejectInvalidSecurityOutcome() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new PlatformAuditEvent(
                        UUID.randomUUID(),
                        PlatformAuditEvent.Source.SECURITY,
                        null,
                        null,
                        null,
                        "LOGIN",
                        "UNKNOWN",
                        FROM
                )
        );
    }

    @Test
    void shouldRejectOutcomeForAccessEvent() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new PlatformAuditEvent(
                        UUID.randomUUID(),
                        PlatformAuditEvent.Source.ACCESS,
                        null,
                        null,
                        null,
                        "ROLE_ASSIGNED",
                        "SUCCESS",
                        FROM
                )
        );
    }

    private PlatformAuditQuery validQuery() {

        return query(
                FROM,
                TO,
                null,
                0,
                20
        );
    }

    private PlatformAuditQuery query(
            Instant from,
            Instant to,
            String action,
            int page,
            int size
    ) {

        return new PlatformAuditQuery(
                from,
                to,
                null,
                null,
                null,
                action,
                page,
                size
        );
    }
}
