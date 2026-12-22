package com.spaflow.website.domain.model;

import com.spaflow.tenant.domain.model.EstablishmentSegment;

import java.net.URI;
import java.util.*;

public record WebsiteContent(

        String name,
        String tagline,
        String description,
        String logoUrl,
        Theme theme,
        Hero hero,
        Contact contact,
        String city,
        String state,
        EstablishmentSegment segment,
        boolean listed,
        List<Section> sections

) {

    public WebsiteContent {

        name = text(name, 150, true);
        tagline = text(tagline, 250, false);
        description = text(description, 4000, false);
        logoUrl = mediaUrl(logoUrl);

        if (theme == null || hero == null) {
            throw new IllegalArgumentException(
                    "Tema e apresentação são obrigatórios."
            );
        }

        contact = contact == null
                ? new Contact(null, null)
                : contact;

        city = text(city, 100, false);
        state = text(state, 2, false);

        if (state != null) {

            state = state.toUpperCase(Locale.ROOT);

            if (!state.matches("[A-Z]{2}")) {
                throw new IllegalArgumentException(
                        "Estado inválido."
                );
            }
        }

        sections = sections == null
                ? List.of()
                : List.copyOf(sections);

        if (sections.size() > 12) {
            throw new IllegalArgumentException(
                    "Quantidade máxima de seções excedida."
            );
        }

        Set<SectionType> types = new HashSet<>();

        for (Section section : sections) {

            if (!types.add(section.type())) {
                throw new IllegalArgumentException(
                        "Tipo de seção duplicado."
                );
            }
        }

        if (listed
                && (city == null
                || state == null
                || segment == null)) {

            throw new IllegalArgumentException(
                    "Cidade, estado e segmento são obrigatórios para divulgação."
            );
        }
    }

    public void validateFor(WebsiteKey key) {

        Objects.requireNonNull(key);

        if (key.isPlatform()) {

            if (listed
                    || segment != null
                    || hero.action() == Action.BOOK) {

                throw new IllegalArgumentException(
                        "Conteúdo incompatível com a página global."
                );
            }

            for (Section section : sections) {

                if (section.type() == SectionType.SERVICES
                        || section.type()
                        == SectionType.PROFESSIONALS) {

                    throw new IllegalArgumentException(
                            "Seção exclusiva dos estabelecimentos."
                    );
                }
            }

        } else {

            if (hero.action() == Action.REGISTER
                    || hero.action() == Action.DIRECTORY
                    || sections.stream().anyMatch(
                    section -> section.type()
                            == SectionType.ESTABLISHMENTS
            )) {

                throw new IllegalArgumentException(
                        "Conteúdo exclusivo da plataforma."
                );
            }
        }

        if (hero.action() == Action.CONTACT
                && contact.email() == null
                && contact.whatsappPhone() == null) {

            throw new IllegalArgumentException(
                    "Configure um contato comercial."
            );
        }
    }

    public WebsiteContent publicView() {

        return new WebsiteContent(
                name,
                tagline,
                description,
                logoUrl,
                theme,
                hero,
                contact,
                city,
                state,
                segment,
                listed,
                sections.stream()
                        .filter(Section::enabled)
                        .toList()
        );
    }

    public static WebsiteContent defaultTenant(String name) {

        return new WebsiteContent(
                name,
                "Bem-vindo ao nosso estabelecimento",
                null,
                null,
                Theme.defaults(),
                new Hero(
                        name,
                        "Conheça nossos serviços.",
                        null,
                        "Agendar atendimento",
                        Action.BOOK
                ),
                new Contact(null, null),
                null,
                null,
                null,
                false,
                List.of()
        );
    }

    public enum FontFamily {
        SANS,
        SERIF,
        MONOSPACE
    }

    public enum Action {
        NONE,
        REGISTER,
        DIRECTORY,
        BOOK,
        CONTACT
    }

    public enum SectionType {
        ABOUT,
        FEATURES,
        SERVICES,
        PROFESSIONALS,
        GALLERY,
        FAQ,
        CONTACT,
        ESTABLISHMENTS,
        CTA
    }

    public record Theme(
            String primaryColor,
            String secondaryColor,
            String backgroundColor,
            String surfaceColor,
            String textColor,
            FontFamily headingFont,
            FontFamily bodyFont,
            int borderRadius
    ) {

        public Theme {

            primaryColor = color(primaryColor);
            secondaryColor = color(secondaryColor);
            backgroundColor = color(backgroundColor);
            surfaceColor = color(surfaceColor);
            textColor = color(textColor);

            if (headingFont == null || bodyFont == null) {
                throw new IllegalArgumentException(
                        "Tipografia obrigatória."
                );
            }

            if (borderRadius < 0 || borderRadius > 32) {
                throw new IllegalArgumentException(
                        "Arredondamento inválido."
                );
            }
        }

        public static Theme defaults() {

            return new Theme(
                    "#65734B",
                    "#B59A63",
                    "#F5F0E6",
                    "#FFFFFF",
                    "#243128",
                    FontFamily.SERIF,
                    FontFamily.SANS,
                    16
            );
        }
    }

    public record Hero(
            String title,
            String subtitle,
            String imageUrl,
            String buttonLabel,
            Action action
    ) {

        public Hero {

            title = text(title, 150, true);
            subtitle = text(subtitle, 500, false);
            imageUrl = mediaUrl(imageUrl);

            if (action == null) {
                throw new IllegalArgumentException(
                        "Ação principal obrigatória."
                );
            }

            buttonLabel = text(
                    buttonLabel,
                    60,
                    action != Action.NONE
            );

            if (action == Action.NONE) {
                buttonLabel = null;
            }
        }
    }

    public record Contact(
            String email,
            String whatsappPhone
    ) {

        public Contact {

            email = text(email, 254, false);

            if (email != null) {

                email = email.toLowerCase(Locale.ROOT);

                if (!email.matches(
                        "[^\\s@]+@[^\\s@]+\\.[^\\s@]+"
                )) {

                    throw new IllegalArgumentException(
                            "E-mail comercial inválido."
                    );
                }
            }

            whatsappPhone = text(
                    whatsappPhone,
                    16,
                    false
            );

            if (whatsappPhone != null
                    && !whatsappPhone.matches(
                    "\\+[1-9][0-9]{7,14}"
            )) {

                throw new IllegalArgumentException(
                        "Telefone comercial inválido."
                );
            }
        }
    }

    public record Section(
            SectionType type,
            String heading,
            String body,
            boolean enabled,
            List<ContentCard> cards
    ) {

        public Section {

            if (type == null) {
                throw new IllegalArgumentException(
                        "Tipo de seção obrigatório."
                );
            }

            heading = text(heading, 150, true);
            body = text(body, 4000, false);

            cards = cards == null
                    ? List.of()
                    : List.copyOf(cards);

            if (cards.size() > 12) {
                throw new IllegalArgumentException(
                        "Quantidade máxima de cartões excedida."
                );
            }
        }
    }

    public record ContentCard(
            String title,
            String body,
            String imageUrl
    ) {

        public ContentCard {

            title = text(title, 150, true);
            body = text(body, 2000, false);
            imageUrl = mediaUrl(imageUrl);
        }
    }

    private static String text(
            String value,
            int max,
            boolean required
    ) {

        if (value == null || value.isBlank()) {

            if (required) {
                throw new IllegalArgumentException(
                        "Conteúdo obrigatório."
                );
            }

            return null;
        }

        String normalized = value.trim();

        if (normalized.length() > max
                || normalized.codePoints().anyMatch(
                code -> Character.isISOControl(code)
                        && code != '\n'
                        && code != '\r'
                        && code != '\t'
        )) {

            throw new IllegalArgumentException(
                    "Conteúdo inválido."
            );
        }

        return normalized;
    }

    private static String color(String value) {

        if (value == null
                || !value.matches("#[0-9a-fA-F]{6}")) {

            throw new IllegalArgumentException(
                    "Cor deve estar no formato hexadecimal."
            );
        }

        return value.toUpperCase(Locale.ROOT);
    }

    private static String mediaUrl(String value) {

        String normalized = text(value, 2048, false);

        if (normalized == null) {
            return null;
        }

        try {

            URI uri = URI.create(normalized);

            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getUserInfo() != null
                    || uri.getFragment() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {

                throw new IllegalArgumentException();
            }

            return uri.toASCIIString();

        } catch (IllegalArgumentException exception) {

            throw new IllegalArgumentException(
                    "URL de imagem HTTPS inválida."
            );
        }
    }
}
