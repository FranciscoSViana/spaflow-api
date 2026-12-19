package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.adapter.in.web.dto.CustomerResponse;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CustomerRecordNumberIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.7");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        TestJwtKeys.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ManageCustomersUseCase customers;

    @Test
    void shouldReturnStableRecordNumberAndAllowTenantScopedSearch() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        jdbc.update("INSERT INTO tenants(id,name,slug) VALUES (?,?,?)", a, "Spa A", "register-" + a);
        jdbc.update("INSERT INTO tenants(id,name,slug) VALUES (?,?,?)", b, "Spa B", "register-" + b);

        var first = customers.create(a, "Maria Teste", "11981111111", "maria@example.test", null);
        var second = customers.create(a, "Ana Teste", "11982222222", "ana@example.test", null);
        var foreign = customers.create(b, "Cliente Outro", "11981111111", null, null);

        assertEquals(1L, first.getRecordNumber().longValue());
        assertEquals(2L, second.getRecordNumber().longValue());
        assertEquals(1L, foreign.getRecordNumber().longValue());
        assertEquals("1", CustomerResponse.from(first).recordNumber());

        var updated = customers.update(a, first.getId(), "Maria Oliveira Teste",
                "11981111111", "maria@example.test", "Teste");
        assertEquals(first.getRecordNumber(), updated.getRecordNumber());
        assertEquals(first.getId(), updated.getId());

        var page = customers.list(a, "000001", PageRequest.of(0, 20));
        assertEquals(1L, page.getTotalElements());
        assertEquals(first.getId(), page.getContent().getFirst().getId());
        assertNotEquals(foreign.getId(), page.getContent().getFirst().getId());
        assertEquals(1L, customers.list(a, "Maria Oliveira", PageRequest.of(0, 20)).getTotalElements());
        assertEquals(1L, customers.list(a, "11982222222", PageRequest.of(0, 20)).getTotalElements());
        assertEquals(1L, customers.list(a, "ana@example.test", PageRequest.of(0, 20)).getTotalElements());
        assertEquals(0L, customers.list(a, "9223372036854775808", PageRequest.of(0, 20)).getTotalElements());
        assertEquals("1", CustomerResponse.from(customers.get(a, first.getId())).recordNumber());
    }
}
