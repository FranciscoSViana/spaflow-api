package com.spaflow.website.domain.model;

import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.website.domain.model.WebsiteContent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class WebsiteContentF9Test {

    private final WebsiteKey platform =
            WebsiteKey.parse("platform");

    private final WebsiteKey tenant =
            WebsiteKey.tenant(UUID.randomUUID());

    @Test
    void shouldNormalizeThemeColors() {

        var theme = theme(
                "#abcdef",
                FontFamily.SERIF,
                FontFamily.SANS,
                24
        );

        assertEquals("#ABCDEF", theme.primaryColor());
        assertEquals(24, theme.borderRadius());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "#123",
            "#12345678",
            "#GGGGGG",
            "red",
            "rgb(255,0,0)",
            "url(https://example.com)"
    })
    void shouldRejectInvalidThemeColors(String value) {

        assertThrows(
                IllegalArgumentException.class,
                () -> theme(
                        value,
                        FontFamily.SERIF,
                        FontFamily.SANS,
                        16
                )
        );
    }

    @Test
    void shouldRejectMissingFonts() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> theme("#FFFFFF", null, FontFamily.SANS, 16)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> theme("#FFFFFF", FontFamily.SERIF, null, 16)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 33, 100})
    void shouldRejectInvalidBorderRadius(int radius) {

        assertThrows(
                IllegalArgumentException.class,
                () -> theme(
                        "#FFFFFF",
                        FontFamily.SERIF,
                        FontFamily.SANS,
                        radius
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 16, 32})
    void shouldAcceptBorderRadiusBoundaries(int radius) {

        assertEquals(
                radius,
                theme(
                        "#FFFFFF",
                        FontFamily.SERIF,
                        FontFamily.SANS,
                        radius
                ).borderRadius()
        );
    }

    @Test
    void shouldRemoveButtonLabelWhenHeroHasNoAction() {

        var hero = new Hero(
                "Bem-vindo",
                null,
                null,
                "Botao desnecessario",
                Action.NONE
        );

        assertNull(hero.buttonLabel());
    }

    @Test
    void shouldRejectInvalidHero() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Hero("Titulo", null, null, null, null)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Hero("Titulo", null, null, null, Action.BOOK)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Hero(" ", null, null, "Agendar", Action.BOOK)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Hero(
                                "Titulo",
                                null,
                                null,
                                "a".repeat(61),
                                Action.CONTACT
                        )
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://example.com/image.png",
            "javascript:alert(1)",
            "data:image/png;base64,AAAA",
            "https:/image.png",
            "https://user@example.com/image.png",
            "https://example.com/image.png#fragment",
            "https://example.com:8443/image.png",
            "https://exa mple.com/image.png"
    })
    void shouldRejectUnsafeOrInvalidMediaUrl(String url) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ContentCard("Imagem", null, url)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/image.png",
            "https://example.com:443/image.png"
    })
    void shouldAcceptHttpsMediaUrl(String url) {

        assertEquals(
                url,
                new ContentCard("Imagem", null, url).imageUrl()
        );
    }

    @Test
    void shouldNormalizeCommercialContact() {

        var contact = new Contact(
                "  OWNER@EXAMPLE.COM  ",
                " +5511987654321 "
        );

        assertEquals(
                "owner@example.com",
                contact.email()
        );

        assertEquals(
                "+5511987654321",
                contact.whatsappPhone()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "invalid",
            "owner@example",
            "owner @example.com",
            "@example.com"
    })
    void shouldRejectInvalidCommercialEmail(String email) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new Contact(email, null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "11987654321",
            "+0123456789",
            "+123",
            "+55 11 987654321"
    })
    void shouldRejectInvalidCommercialPhone(String phone) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new Contact(null, phone)
        );
    }

    @Test
    void shouldRejectListingWithIncompleteLocation() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> content(
                                Action.BOOK, null, null, "SP",
                                EstablishmentSegment.SPA, true, List.of()
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> content(
                                Action.BOOK, null, "Sao Paulo", null,
                                EstablishmentSegment.SPA, true, List.of()
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> content(
                                Action.BOOK, null, "Sao Paulo", "SP",
                                null, true, List.of()
                        )
                )
        );
    }

    @Test
    void shouldNormalizeStateAndDefaultContact() {

        var content = content(
                Action.BOOK,
                null,
                "Sao Paulo",
                "sp",
                EstablishmentSegment.SPA,
                true,
                null
        );

        assertEquals("SP", content.state());
        assertNotNull(content.contact());
        assertNull(content.contact().email());
        assertNull(content.contact().whatsappPhone());
        assertTrue(content.sections().isEmpty());
    }

    @Test
    void shouldRejectInvalidState() {

        assertThrows(
                IllegalArgumentException.class,
                () -> content(
                        Action.BOOK, null, "Sao Paulo", "1",
                        EstablishmentSegment.SPA, false, List.of()
                )
        );
    }

    @Test
    void shouldRejectMissingThemeOrHero() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new WebsiteContent(
                                "Spa", null, null, null,
                                null, hero(Action.BOOK), null,
                                null, null, null, false, null
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new WebsiteContent(
                                "Spa", null, null, null,
                                Theme.defaults(), null, null,
                                null, null, null, false, null
                        )
                )
        );
    }

    @Test
    void shouldRejectDuplicatedSections() {

        var section = section(SectionType.ABOUT, true);

        assertThrows(
                IllegalArgumentException.class,
                () -> content(
                        Action.BOOK, null, null, null, null,
                        false, List.of(section, section)
                )
        );
    }

    @Test
    void shouldRejectExcessiveSections() {

        var sections = Collections.nCopies(
                13,
                section(SectionType.ABOUT, true)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> content(
                        Action.BOOK, null, null, null, null,
                        false, sections
                )
        );
    }

    @Test
    void shouldRejectInvalidSectionAndExcessiveCards() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Section(
                                null, "Sobre", null, true, null
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Section(
                                SectionType.ABOUT,
                                "Sobre",
                                null,
                                true,
                                Collections.nCopies(
                                        13,
                                        new ContentCard("Card", null, null)
                                )
                        )
                )
        );
    }

    @Test
    void shouldAcceptPlatformRegistrationAction() {

        var content = content(
                Action.REGISTER, null, null, null, null,
                false, List.of(
                        section(SectionType.ESTABLISHMENTS, true)
                )
        );

        assertDoesNotThrow(
                () -> content.validateFor(platform)
        );
    }

    @Test
    void shouldRejectBookingOnPlatformWebsite() {

        var content = content(
                Action.BOOK, null, null, null, null,
                false, List.of()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> content.validateFor(platform)
        );
    }

    @Test
    void shouldRejectTenantSegmentOnPlatform() {

        var content = content(
                Action.REGISTER, null, null, null,
                EstablishmentSegment.SPA, false, List.of()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> content.validateFor(platform)
        );
    }

    @Test
    void shouldRejectListedPlatformWebsite() {

        var content = content(
                Action.DIRECTORY, null, "Sao Paulo", "SP",
                EstablishmentSegment.SPA, true, List.of()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> content.validateFor(platform)
        );
    }

    @Test
    void shouldRejectTenantExclusiveSectionsOnPlatform() {

        for (SectionType type : List.of(
                SectionType.SERVICES,
                SectionType.PROFESSIONALS
        )) {

            var content = content(
                    Action.NONE, null, null, null, null,
                    false, List.of(section(type, true))
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> content.validateFor(platform)
            );
        }
    }

    @Test
    void shouldRejectPlatformExclusiveActionsOnTenant() {

        for (Action action : List.of(
                Action.REGISTER,
                Action.DIRECTORY
        )) {

            var content = content(
                    action, null, null, null, null,
                    false, List.of()
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> content.validateFor(tenant)
            );
        }
    }

    @Test
    void shouldRejectDirectorySectionOnTenant() {

        var content = content(
                Action.BOOK, null, null, null, null,
                false, List.of(
                        section(SectionType.ESTABLISHMENTS, true)
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> content.validateFor(tenant)
        );
    }

    @Test
    void shouldRequireContactForContactAction() {

        var content = content(
                Action.CONTACT, null, null, null, null,
                false, List.of()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> content.validateFor(tenant)
        );
    }

    @Test
    void shouldAcceptContactActionWithEmailOrPhone() {

        for (Contact contact : List.of(
                new Contact("owner@example.com", null),
                new Contact(null, "+5511987654321")
        )) {

            var content = content(
                    Action.CONTACT, contact, null, null, null,
                    false, List.of()
            );

            assertDoesNotThrow(
                    () -> content.validateFor(tenant)
            );
        }
    }

    @Test
    void shouldExposeOnlyEnabledSectionsInPublicView() {

        List<Section> sections = new ArrayList<>();

        sections.add(section(SectionType.ABOUT, true));
        sections.add(section(SectionType.GALLERY, false));

        var original = content(
                Action.BOOK, null, null, null, null,
                false, sections
        );

        sections.clear();

        var publicView = original.publicView();

        assertAll(
                () -> assertEquals(2, original.sections().size()),
                () -> assertEquals(1, publicView.sections().size()),
                () -> assertEquals(
                        SectionType.ABOUT,
                        publicView.sections().getFirst().type()
                ),
                () -> assertEquals(original.theme(), publicView.theme()),
                () -> assertEquals(original.hero(), publicView.hero()),
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> original.sections().clear()
                )
        );
    }

    @Test
    void shouldRejectInvalidTextAndAcceptFormattedText() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new ContentCard(" ", null, null)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new ContentCard("a".repeat(151), null, null)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new ContentCard("Titulo", "a\u0000b", null)
                ),
                () -> assertEquals(
                        "Linha 1\nLinha 2\r\n\tLinha 3",
                        new ContentCard(
                                "Titulo",
                                "Linha 1\nLinha 2\r\n\tLinha 3",
                                null
                        ).body()
                )
        );
    }

    @Test
    void shouldCreateValidDefaultTenantPage() {

        var content = WebsiteContent.defaultTenant("Spa da Lu");

        assertAll(
                () -> assertEquals("Spa da Lu", content.name()),
                () -> assertEquals(Action.BOOK, content.hero().action()),
                () -> assertEquals(Theme.defaults(), content.theme()),
                () -> assertFalse(content.listed()),
                () -> assertTrue(content.sections().isEmpty()),
                () -> assertDoesNotThrow(
                        () -> content.validateFor(tenant)
                )
        );
    }

    private Theme theme(
            String color,
            FontFamily heading,
            FontFamily body,
            int radius
    ) {

        return new Theme(
                color,
                "#B59A63",
                "#F5F0E6",
                "#FFFFFF",
                "#243128",
                heading,
                body,
                radius
        );
    }

    private Hero hero(Action action) {

        return new Hero(
                "SpaFlow",
                "Bem-estar",
                null,
                action == Action.NONE ? null : "Continuar",
                action
        );
    }

    private Section section(
            SectionType type,
            boolean enabled
    ) {

        return new Section(
                type,
                "Secao " + type.name(),
                null,
                enabled,
                null
        );
    }

    private WebsiteContent content(
            Action action,
            Contact contact,
            String city,
            String state,
            EstablishmentSegment segment,
            boolean listed,
            List<Section> sections
    ) {

        return new WebsiteContent(
                "SpaFlow",
                null,
                null,
                null,
                Theme.defaults(),
                hero(action),
                contact,
                city,
                state,
                segment,
                listed,
                sections
        );
    }
}
