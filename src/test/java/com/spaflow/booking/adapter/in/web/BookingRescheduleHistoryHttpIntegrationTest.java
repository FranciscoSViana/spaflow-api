package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.support.TestAuthentication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BookingRescheduleHistoryHttpIntegrationTest extends PublicBookingIntegrationTestSupport {
    private static final String PATH = "/api/v1/bookings/{id}/reschedules";

    @Autowired
    BookingRescheduleHistoryRepositoryPort historyRepository;

    @Test
    void authorizedReaderReceivesNumberAndActorsInChronologicalOrder() throws Exception {
        Fixture fixture = createFixture();
        PublicBookingFixture booking = createPublicBooking(fixture);
        UUID tenant = fixture.tenantId();
        UUID reader = createReader(tenant, true, true, true);
        UUID customer = customerId(tenant, booking.bookingId());
        String bookingNumber = jdbc.queryForObject(
                "SELECT record_number::text FROM appointments WHERE tenant_id = ? AND id = ?",
                String.class, tenant, booking.bookingId());
        String memberNumber = jdbc.queryForObject(
                "SELECT record_number::text FROM tenant_memberships WHERE tenant_id = ? AND user_id = ?",
                String.class, tenant, reader);
        String customerNumber = jdbc.queryForObject(
                "SELECT record_number::text FROM customers WHERE tenant_id = ? AND id = ?",
                String.class, tenant, customer);
        String customerName = jdbc.queryForObject(
                "SELECT full_name FROM customers WHERE tenant_id = ? AND id = ?",
                String.class, tenant, customer);

        // Seed audit records in the isolated test database. Actual rescheduling mutation
        // behavior remains covered by RescheduleBookingIntegrationTest.
        Instant changedAt = Instant.now().minusSeconds(60);
        var first = history(tenant, booking.bookingId(), fixture.start(), changedAt,
                BookingActorType.ADMIN_USER, reader, null);
        var second = history(tenant, booking.bookingId(), fixture.start().plusSeconds(7200),
                changedAt.plusSeconds(1), BookingActorType.PUBLIC_CUSTOMER, null, customer);
        var third = history(tenant, booking.bookingId(), fixture.start().plusSeconds(14400),
                changedAt.plusSeconds(2), BookingActorType.SYSTEM, null, null);
        historyRepository.save(second);
        historyRepository.save(first);
        historyRepository.save(third);

        mvc.perform(get(PATH, booking.bookingId()).with(identity(reader, tenant)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(first.id().toString()))
                .andExpect(jsonPath("$[0].bookingId").value(booking.bookingId().toString()))
                .andExpect(jsonPath("$[0].bookingRecordNumber").value(bookingNumber))
                .andExpect(jsonPath("$[0].actorType").value("ADMIN_USER"))
                .andExpect(jsonPath("$[0].changedBy").value(reader.toString()))
                .andExpect(jsonPath("$[0].actorIdentity.recordNumber").value(memberNumber))
                .andExpect(jsonPath("$[0].actorIdentity.name").value("Profissional de Teste"))
                .andExpect(jsonPath("$[0].reason").value("Histórico de teste"))
                .andExpect(jsonPath("$[1].id").value(second.id().toString()))
                .andExpect(jsonPath("$[1].bookingRecordNumber").value(bookingNumber))
                .andExpect(jsonPath("$[1].actorType").value("PUBLIC_CUSTOMER"))
                .andExpect(jsonPath("$[1].actorCustomerId").value(customer.toString()))
                .andExpect(jsonPath("$[1].actorIdentity.recordNumber").value(customerNumber))
                .andExpect(jsonPath("$[1].actorIdentity.name").value(customerName))
                .andExpect(jsonPath("$[2].id").value(third.id().toString()))
                .andExpect(jsonPath("$[2].actorType").value("SYSTEM"))
                .andExpect(jsonPath("$[2].actorIdentity").value(nullValue()));
    }

    @Test
    void readerWithoutComplementaryPermissionsReceivesNoActorIdentities() throws Exception {
        Fixture fixture = createFixture();
        PublicBookingFixture booking = createPublicBooking(fixture);
        UUID tenant = fixture.tenantId();
        UUID actor = createReader(tenant, true, true, true);
        UUID reader = createReader(tenant, true, false, false);
        UUID customer = customerId(tenant, booking.bookingId());

        Instant changedAt = Instant.now().minusSeconds(60);
        historyRepository.save(history(tenant, booking.bookingId(), fixture.start(), changedAt,
                BookingActorType.ADMIN_USER, actor, null));
        historyRepository.save(history(tenant, booking.bookingId(), fixture.start().plusSeconds(7200),
                changedAt.plusSeconds(1), BookingActorType.PUBLIC_CUSTOMER, null, customer));

        mvc.perform(get(PATH, booking.bookingId()).with(identity(reader, tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].bookingRecordNumber").isNotEmpty())
                .andExpect(jsonPath("$[0].actorIdentity").value(nullValue()))
                .andExpect(jsonPath("$[1].actorIdentity").value(nullValue()));
    }

    @Test
    void enforcesAuthenticationPermissionAndTenantIsolation() throws Exception {
        Fixture fixture = createFixture();
        PublicBookingFixture booking = createPublicBooking(fixture);
        UUID tenant = fixture.tenantId();
        UUID reader = createReader(tenant, true, true, true);
        UUID denied = createReader(tenant, false, true, true);
        UUID otherTenant = createFixture().tenantId();
        UUID otherReader = createReader(otherTenant, true, true, true);
        historyRepository.save(history(tenant, booking.bookingId(), fixture.start(),
                Instant.now().minusSeconds(60), BookingActorType.ADMIN_USER, reader, null));

        mvc.perform(get(PATH, booking.bookingId()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(PATH, booking.bookingId()).with(identity(denied, tenant)))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH, booking.bookingId()).with(identity(reader, otherTenant)))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH, booking.bookingId()).with(identity(otherReader, otherTenant)))
                .andExpect(status().isNotFound());
        mvc.perform(get(PATH, booking.bookingId()).with(TestAuthentication.customer(reader)))
                .andExpect(status().isForbidden());
    }

    @Test
    void existingBookingWithoutReschedulesReturnsEmptyArray() throws Exception {
        Fixture fixture = createFixture();
        PublicBookingFixture booking = createPublicBooking(fixture);
        UUID reader = createReader(fixture.tenantId(), true, false, false);

        mvc.perform(get(PATH, booking.bookingId()).with(identity(reader, fixture.tenantId())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    private UUID customerId(UUID tenant, UUID booking) {
        return jdbc.queryForObject(
                "SELECT customer_id FROM appointments WHERE tenant_id = ? AND id = ?",
                UUID.class, tenant, booking);
    }

    private BookingRescheduleHistory history(UUID tenant, UUID booking, Instant start,
            Instant changedAt, BookingActorType type, UUID user, UUID customer) {
        return new BookingRescheduleHistory(UUID.randomUUID(), tenant, booking,
                start, start.plusSeconds(3600), start.plusSeconds(7200), start.plusSeconds(10800),
                user, "Histórico de teste", changedAt, type, customer);
    }

    private UUID createReader(UUID tenant, boolean bookingRead, boolean userRead, boolean customerRead) {
        UUID user = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, status)
                VALUES (?, ?, ?, ?, 'ACTIVE')
                """, user, user + "@example.test", "test-only", "Profissional de Teste");
        jdbc.update("""
                INSERT INTO tenant_memberships (tenant_id, user_id, role, status)
                VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                """, tenant, user);
        permission(tenant, user, "tenant.bookings.read", bookingRead);
        permission(tenant, user, "tenant.users.read", userRead);
        permission(tenant, user, "tenant.customers.read", customerRead);
        return user;
    }

    private void permission(UUID tenant, UUID user, String permission, boolean allowed) {
        jdbc.update("""
                INSERT INTO access_user_overrides (user_id, tenant_id, permission_code, effect)
                VALUES (?, ?, ?, ?)
                """, user, tenant, permission, allowed ? "ALLOW" : "DENY");
    }

    private RequestPostProcessor identity(UUID user, UUID tenant) {
        return TestAuthentication.tenant(user, tenant, "TENANT_STAFF");
    }
}
