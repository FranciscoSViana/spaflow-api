package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.shared.domain.policy.TenantTimezonePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JdbcTenantTimezoneAdapterTest {

    private JdbcTemplate jdbcTemplate;

    private JdbcTenantTimezoneAdapter adapter;

    private UUID tenantId;

    @BeforeEach
    void setUp() {

        jdbcTemplate = mock(JdbcTemplate.class);

        adapter = new JdbcTenantTimezoneAdapter(
                jdbcTemplate
        );

        tenantId = UUID.randomUUID();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UTC",
            "America/Sao_Paulo",
            "America/Manaus",
            "America/New_York",
            "Europe/Lisbon",
            "Asia/Tokyo",
            "Asia/Kathmandu",
            "Australia/Lord_Howe",
            "Pacific/Apia",
            "US/Eastern"
    })
    void shouldResolveSupportedTimezone(
            String timezone
    ) throws SQLException {

        mockTimezoneResult(
                true,
                timezone
        );

        ZoneId result = adapter.timezone(tenantId);

        assertEquals(
                ZoneId.of(timezone),
                result
        );

        verifyTimezoneQuery();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "-03:00",
            "+05:30",
            "+00:00",
            "Z",
            "GMT",
            "GMT-03:00",
            "UTC-03:00",
            "Etc/UTC",
            "Etc/GMT+3",
            "America/Inexistente",
            "america/sao_paulo",
            " America/Sao_Paulo",
            "America/Sao_Paulo "
    })
    void shouldRejectUnsupportedStoredTimezone(
            String timezone
    ) throws SQLException {

        mockTimezoneResult(
                true,
                timezone
        );

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> adapter.timezone(tenantId)
                );

        assertAll(
                () -> assertEquals(
                        "Fuso horário inválido configurado no tenant.",
                        exception.getMessage()
                ),
                () -> assertInstanceOf(
                        IllegalArgumentException.class,
                        exception.getCause()
                ),
                () -> assertEquals(
                        TenantTimezonePolicy.validationMessage(),
                        exception.getCause().getMessage()
                )
        );

        verifyTimezoneQuery();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "   ",
            "\t",
            "\n"
    })
    void shouldRejectMissingStoredTimezone(
            String timezone
    ) throws SQLException {

        mockTimezoneResult(
                true,
                timezone
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> adapter.timezone(tenantId)
                );

        assertEquals(
                "Tenant inexistente ou sem fuso horário.",
                exception.getMessage()
        );

        verifyTimezoneQuery();
    }

    @Test
    void shouldRejectNonexistentTenant()
            throws SQLException {

        mockTimezoneResult(
                false,
                null
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> adapter.timezone(tenantId)
                );

        assertEquals(
                "Tenant inexistente ou sem fuso horário.",
                exception.getMessage()
        );

        verifyTimezoneQuery();
    }

    @Test
    void shouldRejectNullTenantWithoutDatabaseAccess() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> adapter.timezone(null)
                );

        assertEquals(
                "Tenant é obrigatório.",
                exception.getMessage()
        );

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void shouldRejectStoredTimezoneExceedingMaximumLength()
            throws SQLException {

        String timezone = "A".repeat(
                TenantTimezonePolicy.MAX_TIMEZONE_LENGTH + 1
        );

        mockTimezoneResult(
                true,
                timezone
        );

        assertThrows(
                IllegalStateException.class,
                () -> adapter.timezone(tenantId)
        );

        verifyTimezoneQuery();
    }

    private void mockTimezoneResult(
            boolean exists,
            String timezone
    ) throws SQLException {

        ResultSet resultSet = mock(ResultSet.class);

        when(resultSet.next())
                .thenReturn(exists);

        if (exists) {

            when(resultSet.getString("timezone"))
                    .thenReturn(timezone);
        }

        when(jdbcTemplate.query(
                anyString(),
                org.mockito.ArgumentMatchers
                        .<ResultSetExtractor<String>>any(),
                eq(tenantId)
        )).thenAnswer(invocation -> {

            ResultSetExtractor<String> extractor =
                    invocation.getArgument(1);

            return extractor.extractData(resultSet);
        });
    }

    private void verifyTimezoneQuery() {

        verify(jdbcTemplate).query(
                argThat(sql ->
                        sql.contains("SELECT timezone")
                                && sql.contains("FROM tenants")
                                && sql.contains("WHERE id = ?")
                ),
                org.mockito.ArgumentMatchers
                        .<ResultSetExtractor<String>>any(),
                eq(tenantId)
        );
    }
}
