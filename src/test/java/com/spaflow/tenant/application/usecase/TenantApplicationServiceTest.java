package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.exception.TenantAlreadyExistsException;
import com.spaflow.tenant.application.exception.TenantNotFoundException;
import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.application.port.out.TenantAccessProvisioningPort;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.application.port.out.TenantSettingsRepositoryPort;
import com.spaflow.tenant.domain.model.PaymentPolicy;
import com.spaflow.tenant.domain.model.Tenant;
import com.spaflow.tenant.domain.model.TenantSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TenantApplicationServiceTest {

    private TenantApplicationService service;

    private TenantAccessProvisioningPort accessProvisioning;

    private TenantSettingsRepositoryPort settingsRepository;

    @BeforeEach
    void setUp() {

        accessProvisioning = mock(
                TenantAccessProvisioningPort.class
        );

        settingsRepository = mock(
                TenantSettingsRepositoryPort.class
        );

        service = new TenantApplicationService(
                new InMemoryTenantRepository(),
                accessProvisioning,
                settingsRepository
        );
    }

    @Test
    void shouldCreateTenant() {
        Tenant tenant = service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        assertNotNull(tenant.getId());
        assertEquals("Spa da Lu", tenant.getName());
    }

    @Test
    void shouldFindCreatedTenant() {
        Tenant created = service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        Tenant found = service.execute(created.getId());

        assertEquals(created.getId(), found.getId());
    }

    @Test
    void shouldRejectDuplicateSlug() {
        service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        assertThrows(
                TenantAlreadyExistsException.class,
                () -> service.execute(
                        "Outro Spa",
                        "spa-da-lu",
                        "America/Sao_Paulo"
                )
        );
    }

    @Test
    void shouldRejectUnknownTenant() {
        assertThrows(
                TenantNotFoundException.class,
                () -> service.execute(UUID.randomUUID())
        );
    }

    @Test
    void shouldProvisionAccessRolesWhenCreatingTenant() {

        Tenant tenant = service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        verify(accessProvisioning, times(1))
                .provision(tenant.getId());
    }

    @Test
    void shouldNotProvisionRolesWhenSlugAlreadyExists() {

        service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        clearInvocations(accessProvisioning);

        assertThrows(
                TenantAlreadyExistsException.class,
                () -> service.execute(
                        "Outro Spa",
                        "spa-da-lu",
                        "America/Sao_Paulo"
                )
        );

        verifyNoInteractions(accessProvisioning);
    }

    @Test
    void shouldCreateDefaultSettingsWhenCreatingTenant() {

        Tenant tenant = service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        ArgumentCaptor<TenantSettings> captor =
                ArgumentCaptor.forClass(TenantSettings.class);

        verify(settingsRepository, times(1))
                .save(captor.capture());

        TenantSettings settings = captor.getValue();

        assertEquals(
                tenant.getId(),
                settings.tenantId()
        );

        assertEquals(
                tenant.getName(),
                settings.publicName()
        );

        assertEquals(
                PaymentPolicy.NONE,
                settings.paymentPolicy()
        );

        assertEquals(
                30,
                settings.pendingTtlMinutes()
        );

        assertNull(settings.logoUrl());
        assertNull(settings.primaryColor());
        assertNull(settings.secondaryColor());
        assertNull(settings.whatsappPhone());
        assertNull(settings.contactEmail());
    }

    @Test
    void shouldNotCreateSettingsWhenSlugAlreadyExists() {

        service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        clearInvocations(
                settingsRepository,
                accessProvisioning
        );

        assertThrows(
                TenantAlreadyExistsException.class,
                () -> service.execute(
                        "Outro Spa",
                        "spa-da-lu",
                        "America/Sao_Paulo"
                )
        );

        verifyNoInteractions(
                settingsRepository,
                accessProvisioning
        );
    }

    @Test
    void shouldNotProvisionRolesWhenSettingsPersistenceFails() {

        when(settingsRepository.save(any(TenantSettings.class)))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated settings persistence failure"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.execute(
                        "Spa da Lu",
                        "spa-da-lu",
                        "America/Sao_Paulo"
                )
        );

        verifyNoInteractions(accessProvisioning);
    }

    @Test
    void shouldCreateSettingsBeforeProvisioningAccessRoles() {

        Tenant tenant = service.execute(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        var order = inOrder(
                settingsRepository,
                accessProvisioning
        );

        order.verify(settingsRepository)
                .save(argThat(settings ->
                        tenant.getId().equals(
                                settings.tenantId()
                        )
                ));

        order.verify(accessProvisioning)
                .provision(tenant.getId());

        order.verifyNoMoreInteractions();
    }

    private static class InMemoryTenantRepository implements TenantRepositoryPort {

        private final Map<UUID, Tenant> storage =
                new HashMap<>();

        @Override
        public Tenant save(Tenant tenant) {
            storage.put(tenant.getId(), tenant);
            return tenant;
        }

        @Override
        public Optional<Tenant> findById(UUID id) {
            return Optional.ofNullable(storage.get(id));
        }

        @Override
        public boolean existsBySlug(String slug) {
            return storage.values()
                    .stream()
                    .anyMatch(
                            tenant -> tenant.getSlug().equals(slug)
                    );
        }

        @Override
        public TenantPage<Tenant> findAll(int page, int size) {

            if (page < 0) {
                throw new IllegalArgumentException(
                        "A página não pode ser negativa."
                );
            }

            if (size < 1 || size > 100) {
                throw new IllegalArgumentException(
                        "O tamanho da página deve estar entre 1 e 100."
                );
            }

            List<Tenant> ordered = storage.values()
                    .stream()
                    .sorted(
                            Comparator
                                    .comparing(Tenant::getCreatedAt)
                                    .reversed()
                                    .thenComparing(
                                            Tenant::getId,
                                            Comparator.reverseOrder()
                                    )
                    )
                    .toList();

            long totalElements = ordered.size();

            int totalPages = (int) (
                    (totalElements + size - 1) / size
            );

            long offset = (long) page * size;

            List<Tenant> content = ordered.stream()
                    .skip(offset)
                    .limit(size)
                    .toList();

            return new TenantPage<>(
                    content,
                    page,
                    size,
                    totalElements,
                    totalPages
            );
        }
    }
}
