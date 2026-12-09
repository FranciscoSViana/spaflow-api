package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PerformanceDashboardDataIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final String SERVICES =
            "/api/v1/dashboard/services/performance";

    private static final String PROFESSIONALS =
            "/api/v1/dashboard/professionals/performance";

    private static final String CUSTOMERS =
            "/api/v1/dashboard/customers/summary";

    private static final String DEMAND =
            "/api/v1/dashboard/bookings/demand";

    private static final String PERMISSION =
            "tenant.dashboard.performance.read";

    @BeforeEach
    void initializePerformanceDashboard() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                PERMISSION
        );

        grantNotificationPermission(
                readerB,
                tenantB.tenantId(),
                PERMISSION
        );
    }

    @Test
    void shouldReturnEmptyServicePerformance()
            throws Exception {

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0))

                .andExpect(jsonPath("$.items.length()")
                        .value(0));
    }

    @Test
    void shouldReturnEmptyProfessionalPerformance()
            throws Exception {

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0))

                .andExpect(jsonPath("$.items.length()")
                        .value(0));
    }

    @Test
    void shouldSummarizePendingBookingByService()
            throws Exception {

        createPendingBooking(tenantA);

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].id")
                        .value(tenantA.serviceId().toString()))

                .andExpect(jsonPath("$.items[0].bookings.total")
                        .value(1))

                .andExpect(jsonPath("$.items[0].bookings.pendingConfirmation")
                        .value(1))

                .andExpect(jsonPath("$.items[0].completedMinutes")
                        .value(0));
    }

    @Test
    void shouldSummarizePendingBookingByProfessional()
            throws Exception {

        createPendingBooking(tenantA);

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].id")
                        .value(tenantA.professionalId().toString()))

                .andExpect(jsonPath("$.items[0].bookings.total")
                        .value(1))

                .andExpect(jsonPath("$.items[0].bookings.pendingConfirmation")
                        .value(1));
    }

    @Test
    void shouldSummarizeConfirmedBooking()
            throws Exception {

        UUID bookingId = createPendingBooking(tenantA);

        changeBookingStatus(
                tenantA,
                bookingId,
                "CONFIRMED"
        );

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.items[0].bookings.confirmed")
                        .value(1))

                .andExpect(jsonPath("$.items[0].bookings.pendingConfirmation")
                        .value(0))

                .andExpect(jsonPath("$.items[0].completedMinutes")
                        .value(0));
    }

    @Test
    void shouldFilterServicePerformanceByProfessional()
            throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(
                        dashboardRequest(SERVICES)

                                .param(
                                        "professionalId",
                                        tenantA.professionalId()
                                                .toString()
                                )

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].bookings.total")
                        .value(1));
    }

    @Test
    void shouldFilterProfessionalPerformanceByService()
            throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(
                        dashboardRequest(PROFESSIONALS)

                                .param(
                                        "serviceId",
                                        tenantA.serviceId()
                                                .toString()
                                )

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].bookings.total")
                        .value(1));
    }

    @Test
    void shouldRejectForeignServiceAsDataFilter()
            throws Exception {

        createPendingBooking(tenantA);

        createPendingBooking(tenantB);

        mvc.perform(
                        dashboardRequest(SERVICES)

                                .param(
                                        "serviceId",
                                        tenantB.serviceId()
                                                .toString()
                                )

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));
    }

    @Test
    void shouldRejectForeignProfessionalAsDataFilter()
            throws Exception {

        createPendingBooking(tenantA);

        createPendingBooking(tenantB);

        mvc.perform(
                        dashboardRequest(PROFESSIONALS)

                                .param(
                                        "professionalId",
                                        tenantB.professionalId()
                                                .toString()
                                )

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));
    }

    @Test
    void shouldIsolateServicePerformanceBetweenTenants()
            throws Exception {

        createPendingBooking(tenantB);

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));

        requestAsTenantB(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].id")
                        .value(tenantB.serviceId().toString()));
    }

    @Test
    void shouldIsolateProfessionalPerformanceBetweenTenants()
            throws Exception {

        createPendingBooking(tenantB);

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));

        requestAsTenantB(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].id")
                        .value(tenantB.professionalId().toString()));
    }

    @Test
    void shouldReturnZeroCustomerIndicatorsWithoutBookings()
            throws Exception {

        requestAsTenantA(CUSTOMERS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookedCustomers")
                        .value(0))

                .andExpect(jsonPath("$.attendedCustomers")
                        .value(0))

                .andExpect(jsonPath("$.newCustomers")
                        .value(0))

                .andExpect(jsonPath("$.returningCustomers")
                        .value(0))

                .andExpect(jsonPath("$.completedAppointments")
                        .value(0));
    }

    @Test
    void shouldCountBookedCustomerWithoutAttendance()
            throws Exception {

        createPendingBooking(tenantA);

        requestAsTenantA(CUSTOMERS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookedCustomers")
                        .value(1))

                .andExpect(jsonPath("$.attendedCustomers")
                        .value(0))

                .andExpect(jsonPath("$.newCustomers")
                        .value(0))

                .andExpect(jsonPath("$.returningCustomers")
                        .value(0));
    }

    @Test
    void shouldIsolateCustomerIndicatorsBetweenTenants()
            throws Exception {

        createPendingBooking(tenantB);

        requestAsTenantA(CUSTOMERS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookedCustomers")
                        .value(0));

        requestAsTenantB(CUSTOMERS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookedCustomers")
                        .value(1));
    }

    @Test
    void shouldReturn168EmptyDemandBuckets()
            throws Exception {

        requestAsTenantA(DEMAND)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalBookings")
                        .value(0))

                .andExpect(jsonPath("$.items.length()")
                        .value(168))

                .andExpect(jsonPath("$.items[0].dayOfWeek")
                        .value("MONDAY"))

                .andExpect(jsonPath("$.items[0].hour")
                        .value(0))

                .andExpect(jsonPath("$.items[167].dayOfWeek")
                        .value("SUNDAY"))

                .andExpect(jsonPath("$.items[167].hour")
                        .value(23));
    }

    @Test
    void shouldPlaceBookingInCorrectLocalDemandBucket()
            throws Exception {

        createPendingBooking(tenantA);

        var localStart = tenantA.start()
                .atZone(DASHBOARD_ZONE);

        int day = localStart.getDayOfWeek().getValue();

        int hour = localStart.getHour();

        int index = (day - 1) * 24 + hour;

        String path = "$.items[" + index + "]";

        requestAsTenantA(DEMAND)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalBookings")
                        .value(1))

                .andExpect(jsonPath(path + ".isoDayOfWeek")
                        .value(day))

                .andExpect(jsonPath(path + ".hour")
                        .value(hour))

                .andExpect(jsonPath(path + ".bookings.total")
                        .value(1))

                .andExpect(jsonPath(
                        path + ".bookings.pendingConfirmation"
                ).value(1));
    }

    @Test
    void shouldIsolateDemandBetweenTenants()
            throws Exception {

        createPendingBooking(tenantB);

        requestAsTenantA(DEMAND)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalBookings")
                        .value(0));

        requestAsTenantB(DEMAND)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalBookings")
                        .value(1));
    }

    @Test
    void shouldExcludeBookingsOutsidePerformancePeriod()
            throws Exception {

        createPendingBooking(tenantA);

        from = bookingDate(tenantA).plusDays(1);

        to = from;

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));

        requestAsTenantA(CUSTOMERS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookedCustomers")
                        .value(0));

        requestAsTenantA(DEMAND)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalBookings")
                        .value(0));
    }

    private void changeBookingStatus(
            Fixture fixture,
            UUID bookingId,
            String status
    ) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = ?,
                            updated_at = NOW()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                status,
                fixture.tenantId(),
                bookingId
        );

        assertThat(updated).isEqualTo(1);
    }
}
