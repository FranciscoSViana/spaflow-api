package com.spaflow.shared.persistence;

import com.spaflow.shared.adapter.out.persistence.JdbcBusinessRecordNumberQueryAdapter;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class BusinessRecordNumberQueryIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.7");

    @Test
    void resolvesOnlyAuthorizedTenantRecordsAndUsesDecimalStrings() {
        var ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        var reader = new JdbcBusinessRecordNumberQueryAdapter(jdbc);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        UUID professionalA = UUID.randomUUID(), professionalB = UUID.randomUUID();
        for (UUID tenant : List.of(a,b)) {
            jdbc.update("INSERT INTO tenants (id,name,slug,created_at) VALUES (?,?,?,NOW())", tenant, "Spa teste", "test-" + tenant);
        }
        jdbc.update("INSERT INTO professionals (id,tenant_id,full_name,created_at,updated_at) VALUES (?,?,?,NOW(),NOW())",
                professionalA, a, "Profissional A");
        jdbc.update("INSERT INTO professionals (id,tenant_id,full_name,created_at,updated_at) VALUES (?,?,?,NOW(),NOW())",
                professionalB, b, "Profissional B");
        assertEquals("1", reader.tenantNumber(TenantRecordType.PROFESSIONAL, a, professionalA));
        assertEquals("1", reader.tenantNumber(TenantRecordType.PROFESSIONAL, b, professionalB));
        assertEquals(1, reader.tenantNumbers(TenantRecordType.PROFESSIONAL, a, List.of(professionalA, professionalB)).size());
        assertThrows(IllegalStateException.class,
                () -> reader.tenantNumber(TenantRecordType.PROFESSIONAL, a, professionalB));
        assertEquals(professionalA, reader.findTenantRecordId(TenantRecordType.PROFESSIONAL, a, 1).orElseThrow());
        assertEquals(professionalB, reader.findTenantRecordId(TenantRecordType.PROFESSIONAL, b, 1).orElseThrow());
        assertTrue(reader.findTenantRecordId(TenantRecordType.PROFESSIONAL, a, 999).isEmpty());
        assertTrue(reader.tenantNumbers(TenantRecordType.PROFESSIONAL, a, List.of()).isEmpty());
        assertNotEquals(reader.tenantRegistrationNumber(a), reader.tenantRegistrationNumber(b));
        assertEquals(1, reader.tenantRegistrationNumbers(List.of(a)).size());
    }
}
