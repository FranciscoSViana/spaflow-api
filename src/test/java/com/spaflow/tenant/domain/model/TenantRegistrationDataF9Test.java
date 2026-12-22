package com.spaflow.tenant.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class TenantRegistrationDataF9Test {

    @Test
    void shouldNormalizeRegistrationData() {

        var data = create(
                Map.ofEntries(
                        Map.entry("name", "  Spa da Lu  "),
                        Map.entry("slug", "  SPA-DA-LU  "),
                        Map.entry("owner", "  Responsavel  "),
                        Map.entry("email", "  OWNER@EXAMPLE.COM  "),
                        Map.entry("commercialPhone", "+5511987654321"),
                        Map.entry("postalCode", "01234-567"),
                        Map.entry("state", "sp"),
                        Map.entry("website", "https://example.com"),
                        Map.entry("instagram", "https://www.instagram.com/spa")
                ),
                EstablishmentSegment.SPA
        );

        assertAll(
                () -> assertEquals("Spa da Lu", data.establishmentName()),
                () -> assertEquals("spa-da-lu", data.requestedSlug()),
                () -> assertEquals("Responsavel", data.ownerFullName()),
                () -> assertEquals("owner@example.com", data.ownerEmail()),
                () -> assertEquals("SP", data.state()),
                () -> assertEquals("01234567", data.postalCode()),
                () -> assertEquals("+5511987654321", data.commercialPhone()),
                () -> assertEquals("https://example.com", data.websiteUrl()),
                () -> assertEquals(
                        "https://www.instagram.com/spa",
                        data.instagramUrl()
                )
        );
    }

    @Test
    void shouldDefaultTimezoneAndNormalizeOptionalFields() {

        var data = create(
                Map.of(
                        "timezone", " ",
                        "commercialPhone", " ",
                        "postalCode", " ",
                        "description", " ",
                        "website", " ",
                        "instagram", " "
                ),
                EstablishmentSegment.SPA
        );

        assertAll(
                () -> assertEquals("America/Sao_Paulo", data.timezone()),
                () -> assertNull(data.commercialPhone()),
                () -> assertNull(data.postalCode()),
                () -> assertNull(data.description()),
                () -> assertNull(data.websiteUrl()),
                () -> assertNull(data.instagramUrl())
        );
    }

    @Test
    void shouldAcceptValidExplicitTimezone() {

        assertEquals(
                "UTC",
                changed("timezone", "UTC").timezone()
        );
    }

    @Test
    void shouldRejectMissingSegment() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(Map.of(), null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spa--lu",
            "-spa",
            "spa-",
            "spa_lu",
            "spa lu",
            "spa.lu",
            "spá",
            "spa/lu"
    })
    void shouldRejectInvalidSlug(String slug) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("slug", slug)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a",
            "spa",
            "spa-da-lu",
            "spa-2026",
            "123"
    })
    void shouldAcceptValidSlug(String slug) {

        assertEquals(
                slug,
                changed("slug", slug).requestedSlug()
        );
    }

    @Test
    void shouldEnforceSlugLengthBoundary() {

        assertEquals(
                100,
                changed("slug", "a".repeat(100))
                        .requestedSlug().length()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("slug", "a".repeat(101))
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid",
            "@example.com",
            "owner@example",
            "owner @example.com",
            ".owner@example.com",
            "owner.@example.com",
            "ow..ner@example.com",
            "owner@example..com"
    })
    void shouldRejectInvalidEmail(String email) {

        assertThrows(
                IllegalArgumentException.class,
                () -> TenantRegistrationData.normalizeEmail(email)
        );
    }

    @Test
    void shouldEnforceEmailLocalPartLimit() {

        String valid = "a".repeat(64) + "@example.com";
        String invalid = "a".repeat(65) + "@example.com";

        assertEquals(
                valid,
                TenantRegistrationData.normalizeEmail(valid)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> TenantRegistrationData.normalizeEmail(invalid)
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "11987654321",
            "+0123456789",
            "+123",
            "+55119876543212345",
            "+55 11 987654321",
            "+55ABC123456"
    })
    void shouldRejectInvalidPhone(String phone) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("phone", phone)
        );
    }

    @Test
    void shouldRejectInvalidCommercialPhone() {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("commercialPhone", "12345")
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ABCDEF12",
            "1234567",
            "123456789",
            "12.345-67"
    })
    void shouldRejectInvalidPostalCode(String postalCode) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("postalCode", postalCode)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"XX", "ZZ", "S", "ABC"})
    void shouldRejectInvalidState(String state) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("state", state)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Invalid/Timezone",
            "GMT",
            "Etc/GMT+3"
    })
    void shouldRejectInvalidTimezone(String timezone) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("timezone", timezone)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://example.com",
            "javascript:alert(1)",
            "https:/website",
            "https://user@example.com",
            "https://exa mple.com",
            "https://[invalid"
    })
    void shouldRejectInvalidWebsiteUrl(String url) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("website", url)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/spa",
            "https://instagram.com.example.com/spa",
            "https://user@instagram.com/spa",
            "http://instagram.com/spa"
    })
    void shouldRejectInvalidInstagramUrl(String url) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed("instagram", url)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://instagram.com/spa",
            "https://www.instagram.com/spa"
    })
    void shouldAcceptInstagramHosts(String url) {

        assertEquals(
                url,
                changed("instagram", url).instagramUrl()
        );
    }

    @ParameterizedTest
    @MethodSource("invalidFields")
    void shouldRejectInvalidRegistrationFields(
            String field,
            String value
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> changed(field, value)
        );
    }

    private static Stream<Arguments> invalidFields() {

        return Stream.of(
                Arguments.of("name", null),
                Arguments.of("name", " "),
                Arguments.of("name", "a".repeat(151)),
                Arguments.of("name", "Spa\u0000Lu"),
                Arguments.of("owner", " "),
                Arguments.of("owner", "a".repeat(151)),
                Arguments.of("city", null),
                Arguments.of("city", "a".repeat(101)),
                Arguments.of("addressLine", "a".repeat(251)),
                Arguments.of("addressNumber", "1".repeat(31)),
                Arguments.of("addressComplement", "a".repeat(151)),
                Arguments.of("neighborhood", "a".repeat(101)),
                Arguments.of("description", "a".repeat(2001)),
                Arguments.of("website", "a".repeat(2049)),
                Arguments.of("terms", null),
                Arguments.of("terms", "a".repeat(41))
        );
    }

    @Test
    void shouldRedactPersonalDataFromToString() {

        var data = create(
                Map.of(),
                EstablishmentSegment.SPA
        );

        assertEquals(
                "TenantRegistrationData[REDACTED]",
                data.toString()
        );

        assertFalse(
                data.toString().contains(data.ownerEmail())
        );

        assertFalse(
                data.toString().contains(data.phone())
        );
    }

    private TenantRegistrationData changed(
            String field,
            String value
    ) {

        Map<String, String> overrides = new HashMap<>();

        overrides.put(field, value);

        return create(
                overrides,
                EstablishmentSegment.SPA
        );
    }

    private TenantRegistrationData create(
            Map<String, String> overrides,
            EstablishmentSegment segment
    ) {

        return new TenantRegistrationData(
                overrides.getOrDefault("name", "Spa da Lu"),
                overrides.getOrDefault("slug", "spa-da-lu"),
                segment,
                overrides.getOrDefault("owner", "Responsavel"),
                overrides.getOrDefault("email", "owner@example.com"),
                overrides.getOrDefault("phone", "+5511987654321"),
                overrides.get("commercialPhone"),
                overrides.get("postalCode"),
                overrides.getOrDefault("city", "Sao Paulo"),
                overrides.getOrDefault("state", "SP"),
                overrides.get("addressLine"),
                overrides.get("addressNumber"),
                overrides.get("addressComplement"),
                overrides.get("neighborhood"),
                overrides.get("description"),
                overrides.get("website"),
                overrides.get("instagram"),
                overrides.get("timezone"),
                overrides.getOrDefault("terms", "v1")
        );
    }
}
