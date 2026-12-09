package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DashboardSecurityIntegrationTest extends DashboardIntegrationTestSupport {

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldRejectUnauthenticatedRequests(
            String endpoint
    ) throws Exception {

        mvc.perform(
                dashboardRequest(endpoint)
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldRejectUserWithoutDashboardPermission(
            String endpoint
    ) throws Exception {

        mvc.perform(

                dashboardRequest(endpoint)

                        .with(restrictedIdentity())

        ).andExpect(
                status().isForbidden()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldAllowAuthorizedTenantA(
            String endpoint
    ) throws Exception {

        requestAsTenantA(endpoint)

                .andExpect(status().isOk())

                .andExpect(
                        header().string(
                                "Cache-Control",
                                "no-store"
                        )
                );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldAllowAuthorizedTenantB(
            String endpoint
    ) throws Exception {

        requestAsTenantB(endpoint)

                .andExpect(status().isOk())

                .andExpect(
                        header().string(
                                "Cache-Control",
                                "no-store"
                        )
                );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldRejectCrossTenantIdentity(
            String endpoint
    ) throws Exception {

        mvc.perform(

                dashboardRequest(endpoint)

                        .with(
                                identity(
                                        readerA,
                                        tenantB.tenantId()
                                )
                        )

        ).andExpect(
                status().isForbidden()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldRespectExplicitPermissionDenial(
            String endpoint
    ) throws Exception {

        denyNotificationPermission(

                readerA,

                tenantA.tenantId(),

                DASHBOARD_PERMISSION
        );

        requestAsTenantA(endpoint)

                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldRejectInvertedPeriod(
            String endpoint
    ) throws Exception {

        mvc.perform(

                get(endpoint)

                        .with(readerAIdentity())

                        .param("from", to.toString())

                        .param("to", from.toString())

        ).andExpect(
                status().isBadRequest()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            OPERATIONAL_ENDPOINT,
            TREND_ENDPOINT,
            OCCUPANCY_ENDPOINT
    })
    void shouldRejectMissingPeriod(
            String endpoint
    ) throws Exception {

        mvc.perform(

                get(endpoint)

                        .with(readerAIdentity())

        ).andExpect(
                status().isBadRequest()
        );
    }
}
