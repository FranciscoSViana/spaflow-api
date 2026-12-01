package com.spaflow.tenant.domain.model;

import com.spaflow.shared.domain.policy.TenantTimezonePolicy;
import com.spaflow.tenant.domain.exception.TenantDomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TenantTimezoneValidationTest {

    private static final String NAME = "Spa da Lu";

    private static final String SLUG = "spa-da-lu";

    private static final Instant CREATED_AT = Instant.parse("2026-11-01T12:00:00Z");

    private static final Instant UPDATED_AT = Instant.parse("2026-11-02T12:00:00Z");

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
    void shouldCreateTenantWithSupportedTimezone(
            String timezone
    ) {

        Tenant tenant = Tenant.create(
                NAME,
                SLUG,
                timezone
        );

        assertAll(
                () -> assertNotNull(tenant.getId()),
                () -> assertEquals(NAME, tenant.getName()),
                () -> assertEquals(SLUG, tenant.getSlug()),
                () -> assertEquals(
                        timezone,
                        tenant.getTimezone()
                ),
                () -> assertEquals(
                        TenantStatus.ACTIVE,
                        tenant.getStatus()
                ),
                () -> assertNotNull(tenant.getCreatedAt()),
                () -> assertEquals(
                        tenant.getCreatedAt(),
                        tenant.getUpdatedAt()
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "-03:00",
            "+05:30",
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
    void shouldRejectTenantCreationWithUnsupportedTimezone(
            String timezone
    ) {

        TenantDomainException exception =
                assertThrows(
                        TenantDomainException.class,
                        () -> Tenant.create(
                                NAME,
                                SLUG,
                                timezone
                        )
                );

        assertEquals(
                TenantTimezonePolicy.validationMessage(),
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UTC",
            "America/Sao_Paulo",
            "America/New_York",
            "Europe/Lisbon",
            "Asia/Kathmandu",
            "Australia/Lord_Howe"
    })
    void shouldRestoreTenantWithSupportedTimezone(
            String timezone
    ) {

        UUID tenantId = UUID.randomUUID();

        Tenant tenant = Tenant.restore(
                tenantId,
                NAME,
                SLUG,
                TenantStatus.ACTIVE,
                timezone,
                CREATED_AT,
                UPDATED_AT
        );

        assertAll(
                () -> assertEquals(
                        tenantId,
                        tenant.getId()
                ),
                () -> assertEquals(
                        timezone,
                        tenant.getTimezone()
                ),
                () -> assertEquals(
                        CREATED_AT,
                        tenant.getCreatedAt()
                ),
                () -> assertEquals(
                        UPDATED_AT,
                        tenant.getUpdatedAt()
                ),
                () -> assertEquals(
                        TenantStatus.ACTIVE,
                        tenant.getStatus()
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "-03:00",
            "+00:00",
            "GMT",
            "Etc/UTC",
            "Etc/GMT+3",
            "America/Inexistente",
            "America/Sao_Paulo "
    })
    void shouldRejectRestorationWithUnsupportedTimezone(
            String timezone
    ) {

        TenantDomainException exception =
                assertThrows(
                        TenantDomainException.class,
                        () -> Tenant.restore(
                                UUID.randomUUID(),
                                NAME,
                                SLUG,
                                TenantStatus.ACTIVE,
                                timezone,
                                CREATED_AT,
                                UPDATED_AT
                        )
                );

        assertEquals(
                TenantTimezonePolicy.validationMessage(),
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectTimezoneExceedingMaximumLength() {

        String timezone = "A".repeat(
                TenantTimezonePolicy.MAX_TIMEZONE_LENGTH + 1
        );

        assertThrows(
                TenantDomainException.class,
                () -> Tenant.create(
                        NAME,
                        SLUG,
                        timezone
                )
        );
    }

    @Test
    void shouldPreserveNameAndSlugNormalization() {

        Tenant tenant = Tenant.create(
                "  Spa da Lu  ",
                "  SPA-DA-LU  ",
                "America/Sao_Paulo"
        );

        assertAll(
                () -> assertEquals(
                        NAME,
                        tenant.getName()
                ),
                () -> assertEquals(
                        SLUG,
                        tenant.getSlug()
                ),
                () -> assertEquals(
                        "America/Sao_Paulo",
                        tenant.getTimezone()
                )
        );
    }

    @Test
    void shouldPreserveRegionalTimezoneAlias() {

        Tenant tenant = Tenant.create(
                NAME,
                SLUG,
                "US/Eastern"
        );

        assertEquals(
                "US/Eastern",
                tenant.getTimezone()
        );
    }

    @Test
    void shouldPreserveSuspendedTenantDuringRestoration() {

        Tenant tenant = Tenant.restore(
                UUID.randomUUID(),
                NAME,
                SLUG,
                TenantStatus.SUSPENDED,
                "America/Sao_Paulo",
                CREATED_AT,
                UPDATED_AT
        );

        assertAll(
                () -> assertEquals(
                        TenantStatus.SUSPENDED,
                        tenant.getStatus()
                ),
                () -> assertFalse(
                        tenant.canOperate()
                ),
                () -> assertEquals(
                        "America/Sao_Paulo",
                        tenant.getTimezone()
                )
        );
    }
}
