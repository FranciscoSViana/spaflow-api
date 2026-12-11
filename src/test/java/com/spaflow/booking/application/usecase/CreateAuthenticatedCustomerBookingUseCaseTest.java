package com.spaflow.booking.application.usecase;

import com.spaflow.customer.application.exception.CustomerRelationshipRequiredException;
import com.spaflow.customer.application.port.in.ResolveAuthenticatedCustomerUseCase;
import com.spaflow.service.application.port.out.PublicCatalogQueryPort;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.shared.domain.exception.PublicCatalogUnavailableException;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CreateAuthenticatedCustomerBookingUseCaseTest {

    private FindPublicTenantUseCase tenants;

    private PublicCatalogQueryPort catalog;

    private ResolveAuthenticatedCustomerUseCase customers;

    private CreateIdempotentBookingUseCase bookings;

    private ScheduleLockPort scheduleLock;

    private CreateAuthenticatedCustomerBookingUseCase useCase;

    private final UUID userId = UUID.randomUUID();

    private final UUID tenantId = UUID.randomUUID();

    private final UUID customerId = UUID.randomUUID();

    private final UUID serviceId = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    private final UUID key = UUID.randomUUID();

    private final String slug = "spa-da-lu";

    private final String phone = "+5511999999999";

    private final Instant start =
            Instant.parse("2027-01-06T13:00:00Z");

    @BeforeEach
    void setUp() {

        tenants = mock(FindPublicTenantUseCase.class);

        catalog = mock(PublicCatalogQueryPort.class);

        customers = mock(
                ResolveAuthenticatedCustomerUseCase.class
        );

        bookings = mock(
                CreateIdempotentBookingUseCase.class
        );

        scheduleLock = mock(ScheduleLockPort.class);

        useCase =
                new CreateAuthenticatedCustomerBookingUseCase(
                        tenants,
                        catalog,
                        customers,
                        bookings,
                        scheduleLock
                );
    }

    @Test
    void shouldRejectMissingIdentity() {

        assertThrows(
                NullPointerException.class,
                () -> useCase.execute(
                        null,
                        slug,
                        key,
                        command()
                )
        );

        verifyNoInteractions(
                tenants,
                catalog,
                customers,
                bookings,
                scheduleLock
        );
    }

    @Test
    void shouldRejectMissingIdempotencyKey() {

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        userId,
                        slug,
                        null,
                        command()
                )
        );

        verifyNoInteractions(
                tenants,
                catalog,
                customers,
                bookings
        );
    }

    @Test
    void shouldRejectMissingCommand() {

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        userId,
                        slug,
                        key,
                        null
                )
        );

        verifyNoInteractions(
                tenants,
                customers,
                bookings
        );
    }

    @Test
    void shouldRejectExcessiveCustomerMessage() {

        var invalid =
                new CreateAuthenticatedCustomerBookingUseCase.Command(
                        serviceId,
                        professionalId,
                        start,
                        phone,
                        "a".repeat(1001)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        userId,
                        slug,
                        key,
                        invalid
                )
        );

        verifyNoInteractions(
                tenants,
                customers,
                bookings
        );
    }

    @Test
    void shouldRejectNonPublicService() {

        configureTenant();

        when(catalog.findServices(tenantId))
                .thenReturn(List.of());

        assertThrows(
                PublicCatalogUnavailableException.class,
                () -> useCase.execute(
                        userId,
                        slug,
                        key,
                        command()
                )
        );

        verifyNoInteractions(customers, bookings);
    }

    @Test
    void shouldRejectNonPublicProfessional() {

        configureTenant();

        configureService();

        when(catalog.findProfessionals(
                tenantId,
                serviceId
        )).thenReturn(List.of());

        assertThrows(
                PublicCatalogUnavailableException.class,
                () -> useCase.execute(
                        userId,
                        slug,
                        key,
                        command()
                )
        );

        verifyNoInteractions(customers, bookings);
    }

    @Test
    void shouldRejectTenantChangedDuringOperation() {

        var first = publicTenant(tenantId);

        var second = publicTenant(UUID.randomUUID());

        when(tenants.execute(slug))
                .thenReturn(first, second);

        assertThrows(
                IllegalStateException.class,
                () -> useCase.execute(
                        userId,
                        slug,
                        key,
                        command()
                )
        );

        verifyNoInteractions(
                catalog,
                customers,
                bookings
        );
    }

    @Test
    void shouldNotCreateBookingWhenRelationshipIsRequired() {

        configurePublicCatalog();

        when(customers.resolve(
                userId,
                tenantId,
                phone
        )).thenThrow(
                new CustomerRelationshipRequiredException()
        );

        assertThrows(
                CustomerRelationshipRequiredException.class,
                () -> useCase.execute(
                        userId,
                        slug,
                        key,
                        command()
                )
        );

        verifyNoInteractions(bookings);
    }

    @Test
    void shouldReuseExistingBookingCore() {

        configurePublicCatalog();

        when(customers.resolve(
                userId,
                tenantId,
                phone
        )).thenReturn(customerId);

        var expected =
                new CreateIdempotentBookingUseCase.Result(
                        null,
                        false
                );

        when(bookings.execute(
                eq(tenantId),
                eq(internalKey(userId)),
                eq(customerId),
                eq(professionalId),
                eq(serviceId),
                eq(start),
                eq("Massagem"),
                isNull(),
                any()
        )).thenReturn(expected);

        var result = useCase.execute(
                userId,
                slug,
                key,
                command()
        );

        assertSame(expected, result);

        InOrder order = inOrder(
                tenants,
                scheduleLock,
                catalog,
                customers,
                bookings
        );

        order.verify(tenants).execute(slug);

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(tenants).execute(slug);

        order.verify(catalog).findServices(tenantId);

        order.verify(catalog).findProfessionals(
                tenantId,
                serviceId
        );

        order.verify(customers).resolve(
                userId,
                tenantId,
                phone
        );

        order.verify(bookings).execute(
                eq(tenantId),
                eq(internalKey(userId)),
                eq(customerId),
                eq(professionalId),
                eq(serviceId),
                eq(start),
                eq("Massagem"),
                isNull(),
                argThat(override ->
                        !override.authorized()
                )
        );
    }

    @Test
    void shouldNamespaceIdempotencyByCustomerAccount() {

        configurePublicCatalog();

        UUID anotherUserId = UUID.randomUUID();

        UUID anotherCustomerId = UUID.randomUUID();

        when(customers.resolve(
                userId,
                tenantId,
                phone
        )).thenReturn(customerId);

        when(customers.resolve(
                anotherUserId,
                tenantId,
                phone
        )).thenReturn(anotherCustomerId);

        useCase.execute(
                userId,
                slug,
                key,
                command()
        );

        useCase.execute(
                anotherUserId,
                slug,
                key,
                command()
        );

        verify(bookings).execute(
                eq(tenantId),
                eq(internalKey(userId)),
                eq(customerId),
                eq(professionalId),
                eq(serviceId),
                eq(start),
                eq("Massagem"),
                isNull(),
                any()
        );

        verify(bookings).execute(
                eq(tenantId),
                eq(internalKey(anotherUserId)),
                eq(anotherCustomerId),
                eq(professionalId),
                eq(serviceId),
                eq(start),
                eq("Massagem"),
                isNull(),
                any()
        );

        assertNotEquals(
                internalKey(userId),
                internalKey(anotherUserId)
        );
    }

    private void configureTenant() {

        when(tenants.execute(slug))
                .thenReturn(publicTenant(tenantId));
    }

    private FindPublicTenantUseCase.PublicTenant publicTenant(
            UUID id
    ) {

        return new FindPublicTenantUseCase.PublicTenant(
                id,
                slug,
                "Spa da Lu",
                null,
                null,
                null,
                "America/Sao_Paulo"
        );
    }

    private void configureService() {

        var service = mock(
                PublicCatalogQueryPort.PublicService.class
        );

        when(service.id()).thenReturn(serviceId);

        when(catalog.findServices(tenantId))
                .thenReturn(List.of(service));
    }

    private void configurePublicCatalog() {

        configureTenant();

        configureService();

        var professional = mock(
                PublicCatalogQueryPort.PublicProfessional.class
        );

        when(professional.id())
                .thenReturn(professionalId);

        when(catalog.findProfessionals(
                tenantId,
                serviceId
        )).thenReturn(List.of(professional));
    }

    private String internalKey(UUID id) {

        return "customer-booking:"
                + id
                + ":"
                + key;
    }

    private CreateAuthenticatedCustomerBookingUseCase.Command command() {

        return new CreateAuthenticatedCustomerBookingUseCase.Command(
                serviceId,
                professionalId,
                start,
                phone,
                "Massagem"
        );
    }
}
