package com.spaflow.dashboard.support;

import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

public abstract class DashboardIntegrationTestSupport
        extends NotificationSecurityIntegrationTestSupport {

    protected static final String OPERATIONAL_ENDPOINT =
            "/api/v1/dashboard/operational";

    protected static final String TREND_ENDPOINT =
            "/api/v1/dashboard/bookings/trend";

    protected static final String OCCUPANCY_ENDPOINT =
            "/api/v1/dashboard/occupancy";

    protected static final String DASHBOARD_PERMISSION =
            "tenant.dashboard.operational.read";

    protected static final ZoneId DASHBOARD_ZONE =
            ZoneId.of("America/Sao_Paulo");

    protected LocalDate from;

    protected LocalDate to;

    @BeforeEach
    void initializeDashboardSupport() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                DASHBOARD_PERMISSION
        );

        grantNotificationPermission(
                readerB,
                tenantB.tenantId(),
                DASHBOARD_PERMISSION
        );

        from = bookingDate(tenantA);

        to = from.plusDays(2);
    }

    protected LocalDate bookingDate(Fixture fixture) {

        return fixture.start()
                .atZone(DASHBOARD_ZONE)
                .toLocalDate();
    }

    protected MockHttpServletRequestBuilder dashboardRequest(
            String endpoint
    ) {

        return get(endpoint)

                .param("from", from.toString())

                .param("to", to.toString());
    }

    protected ResultActions requestAsTenantA(
            String endpoint
    ) throws Exception {

        return mvc.perform(

                dashboardRequest(endpoint)

                        .with(readerAIdentity())
        );
    }

    protected ResultActions requestAsTenantB(
            String endpoint
    ) throws Exception {

        return mvc.perform(

                dashboardRequest(endpoint)

                        .with(readerBIdentity())
        );
    }

    protected UUID createPendingBooking(
            Fixture fixture
    ) throws Exception {

        return createPublicBooking(fixture)
                .bookingId();
    }

    protected Instant localInstant(
            LocalDate date,
            int hour,
            int minute
    ) {

        return date.atTime(hour, minute)
                .atZone(DASHBOARD_ZONE)
                .toInstant();
    }

    protected void insertBlock(

            Fixture fixture,

            UUID professionalId,

            Instant start,

            Instant end

    ) {

        int affected = jdbc.update(
                """
                        INSERT INTO availability_blocks (
                            id,
                            tenant_id,
                            professional_id,
                            starts_at,
                            ends_at,
                            reason
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,

                UUID.randomUUID(),

                fixture.tenantId(),

                professionalId,

                Timestamp.from(start),

                Timestamp.from(end),

                "Dashboard integration test"
        );

        assertThat(affected).isEqualTo(1);
    }
}
