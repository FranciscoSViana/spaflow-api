package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.application.usecase.ListTenantsService;
import com.spaflow.tenant.domain.model.Tenant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ListTenantsServiceTest {

    private TenantRepositoryPort repository;
    private ListTenantsService service;

    @BeforeEach
    void setUp() {
        repository = mock(TenantRepositoryPort.class);
        service = new ListTenantsService(repository);
    }

    @Test
    void shouldListTenantsWithPagination() {

        Tenant tenant = Tenant.create(
                "Spa do Dev",
                "spa-do-dev",
                "America/Sao_Paulo"
        );

        TenantPage<Tenant> page = new TenantPage<>(
                List.of(tenant),
                0,
                10,
                1,
                1
        );

        when(repository.findAll(0, 10))
                .thenReturn(page);

        TenantPage<Tenant> result = service.execute(0, 10);

        assertEquals(1, result.content().size());
        assertEquals(1, result.totalElements());
        assertEquals("Spa do Dev", result.content().getFirst().getName());

        verify(repository).findAll(0, 10);
    }

    @Test
    void shouldRejectNegativePage() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.execute(-1, 10)
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectPageSizeAboveLimit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.execute(0, 101)
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectZeroPageSize() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.execute(0, 0)
        );

        verifyNoInteractions(repository);
    }
}
