package com.spaflow.website.integration;

import com.spaflow.shared.support.TestJwtKeys;
import com.spaflow.tenant.application.port.in.CreateTenantUseCase;
import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.website.application.port.in.WebsiteUseCase;
import com.spaflow.website.application.port.in.WebsiteUseCase.WebsiteException;
import com.spaflow.website.domain.model.WebsiteContent;
import com.spaflow.website.domain.model.WebsiteKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.enabled=false",
        "spaflow.security.audit.outbox.scheduler-enabled=false",
        "spaflow.notification.worker.enabled=false",
        "spaflow.notification.reconciliation.enabled=false",
        "spaflow.notification.delivery.email.enabled=false",
        "spaflow.notification.delivery.sms.enabled=false",
        "spaflow.tenant.registration.invitation-scheduler-enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class WebsiteCmsIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17.7");

    private static final String NOTIFICATION_KEY =
            generateNotificationKey();

    @DynamicPropertySource
    static void configureDatabase(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                POSTGRES::getUsername
        );

        registry.add(
                "spring.datasource.password",
                POSTGRES::getPassword
        );

        registry.add(
                "spaflow.notification.crypto.active-key-version",
                () -> "v1"
        );

        registry.add(
                "spaflow.notification.crypto.keys.v1",
                () -> NOTIFICATION_KEY
        );

        TestJwtKeys.register(registry);
    }

    private static String generateNotificationKey() {

        byte[] bytes = new byte[32];

        new SecureRandom().nextBytes(bytes);

        return Base64.getEncoder().encodeToString(bytes);
    }

    @Autowired
    private WebsiteUseCase website;

    @Autowired
    private CreateTenantUseCase createTenant;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    private UUID tenantA;
    private UUID tenantB;
    private UUID ownerA;
    private UUID ownerB;
    private String slugA;
    private String slugB;

    @BeforeEach
    void setUp() {

        slugA = "spa-" + UUID.randomUUID();
        slugB = "spa-" + UUID.randomUUID();

        tenantA = createTenant.execute(
                "Estabelecimento A",
                slugA,
                "America/Sao_Paulo"
        ).getId();

        tenantB = createTenant.execute(
                "Estabelecimento B",
                slugB,
                "America/Sao_Paulo"
        ).getId();

        ownerA = createMember(
                tenantA,
                "TENANT_OWNER"
        );

        ownerB = createMember(
                tenantB,
                "TENANT_OWNER"
        );
    }

    @Test
    void shouldPublishInitialPlatformWebsite() throws Exception {

        var page = website.publicPlatform();

        assertEquals("SpaFlow", page.content().name());
        assertEquals(1, page.version());

        mockMvc.perform(
                        get("/api/v1/website/public/platform")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.name").value("SpaFlow"));
    }

    @Test
    void shouldReturnVirtualDraftWithoutCreatingDatabaseRecord() {

        var editor = website.getEditor(
                WebsiteKey.tenant(tenantA)
        );

        assertEquals(0L, editor.revision());
        assertNull(editor.draftVersion());
        assertNull(editor.publishedVersion());

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM public.website_sites
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantA
        );

        assertEquals(0L, count);
    }

    @Test
    void shouldNotExposeUnpublishedDraft() throws Exception {

        website.save(
                WebsiteKey.tenant(tenantA),
                0,
                content("Rascunho privado", true),
                ownerA
        );

        assertThrows(
                WebsiteException.class,
                () -> website.publicTenant(slugA)
        );

        mockMvc.perform(
                get(
                        "/api/v1/website/public/establishments/{slug}",
                        slugA
                )
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldPublishTenantWithoutEnablingBooking() {

        var saved = website.save(
                WebsiteKey.tenant(tenantA),
                0,
                content("Spa publicado", false),
                ownerA
        );

        website.publish(
                WebsiteKey.tenant(tenantA),
                saved.revision(),
                ownerA
        );

        var page = website.publicTenant(slugA);

        assertEquals("Spa publicado", page.content().name());

        assertFalse(page.bookingEnabled());
    }

    @Test
    void shouldKeepPublishedVersionWhenDraftChanges() {

        var first = saveAndPublish(
                tenantA,
                ownerA,
                "Versao publica",
                true
        );

        var second = website.save(
                WebsiteKey.tenant(tenantA),
                first.revision(),
                content("Novo rascunho", true),
                ownerA
        );

        assertEquals(
                Integer.valueOf(2),
                second.draftVersion()
        );

        assertEquals(
                Integer.valueOf(1),
                second.publishedVersion()
        );

        assertEquals(
                "Versao publica",
                website.publicTenant(slugA)
                        .content().name()
        );
    }

    @Test
    void shouldRejectOutdatedRevision() {

        var saved = website.save(
                WebsiteKey.tenant(tenantA),
                0,
                content("Primeira versao", false),
                ownerA
        );

        var exception = assertThrows(
                WebsiteException.class,
                () -> website.save(
                        WebsiteKey.tenant(tenantA),
                        0,
                        content("Edicao desatualizada", false),
                        ownerA
                )
        );

        assertEquals(
                WebsiteUseCase.FailureReason.REVISION_CONFLICT,
                exception.reason()
        );

        assertEquals(
                saved.revision(),
                website.getEditor(
                        WebsiteKey.tenant(tenantA)
                ).revision()
        );
    }

    @Test
    void shouldRestorePreviousVersionAsNewDraft() {

        var first = saveAndPublish(
                tenantA,
                ownerA,
                "Conteudo original",
                true
        );

        var second = website.save(
                WebsiteKey.tenant(tenantA),
                first.revision(),
                content("Conteudo novo", true),
                ownerA
        );

        var restored = website.restore(
                WebsiteKey.tenant(tenantA),
                second.revision(),
                1,
                ownerA
        );

        assertEquals(
                Integer.valueOf(3),
                restored.draftVersion()
        );

        assertEquals(
                "Conteudo original",
                restored.content().name()
        );

        assertEquals(
                Integer.valueOf(1),
                restored.publishedVersion()
        );

        assertEquals(
                3,
                website.history(
                        WebsiteKey.tenant(tenantA),
                        0,
                        20
                ).size()
        );
    }

    @Test
    void shouldHideUnpublishedTenantFromDirectory() {

        String name = "Catalogo-" + UUID.randomUUID();

        var published = saveAndPublish(
                tenantA,
                ownerA,
                name,
                true
        );

        assertEquals(
                1,
                website.directory(
                        name,
                        EstablishmentSegment.SPA,
                        0,
                        20
                ).content().size()
        );

        website.unpublish(
                WebsiteKey.tenant(tenantA),
                published.revision(),
                ownerA
        );

        assertTrue(
                website.directory(
                        name,
                        null,
                        0,
                        20
                ).content().isEmpty()
        );

        assertThrows(
                WebsiteException.class,
                () -> website.publicTenant(slugA)
        );
    }

    @Test
    void shouldNotListTenantWithoutExplicitConsent() {

        String name = "Nao listado-" + UUID.randomUUID();

        saveAndPublish(
                tenantA,
                ownerA,
                name,
                false
        );

        assertEquals(
                name,
                website.publicTenant(slugA)
                        .content().name()
        );

        assertTrue(
                website.directory(
                        name,
                        null,
                        0,
                        20
                ).content().isEmpty()
        );
    }

    @Test
    void shouldHideSuspendedTenant() {

        String name = "Suspenso-" + UUID.randomUUID();

        saveAndPublish(
                tenantA,
                ownerA,
                name,
                true
        );

        jdbc.update(
                """
                        UPDATE public.tenants
                        SET status = 'SUSPENDED'
                        WHERE id = ?
                        """,
                tenantA
        );

        assertThrows(
                WebsiteException.class,
                () -> website.publicTenant(slugA)
        );

        assertTrue(
                website.directory(
                        name,
                        null,
                        0,
                        20
                ).content().isEmpty()
        );
    }

    @Test
    void shouldExcludeDisabledSectionsFromPublicContent() {

        saveAndPublish(
                tenantA,
                ownerA,
                "Spa com secoes",
                true
        );

        var sections = website.publicTenant(slugA)
                .content().sections();

        assertEquals(1, sections.size());

        assertTrue(
                sections.stream()
                        .allMatch(WebsiteContent.Section::enabled)
        );

        assertEquals(
                WebsiteContent.SectionType.ABOUT,
                sections.getFirst().type()
        );
    }

    @Test
    void shouldRejectUnsafeMediaUrl() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new WebsiteContent.Hero(
                        "Apresentacao",
                        "Subtitulo",
                        "javascript:alert(1)",
                        "Contato",
                        WebsiteContent.Action.CONTACT
                )
        );
    }

    @Test
    void shouldSerializeConcurrentDraftWrites() throws Exception {

        try (var executor = Executors.newFixedThreadPool(2)) {

            var first = executor.submit(
                    () -> attemptSave("Edicao A")
            );

            var second = executor.submit(
                    () -> attemptSave("Edicao B")
            );

            int success = first.get(
                    30,
                    TimeUnit.SECONDS
            ) + second.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertEquals(1, success);

            assertEquals(
                    1,
                    website.history(
                            WebsiteKey.tenant(tenantA),
                            0,
                            20
                    ).size()
            );
        }
    }

    @Test
    void shouldRejectAnonymousEditorAccess() throws Exception {

        mockMvc.perform(
                get(
                        "/api/v1/website/admin/{key}",
                        tenantA
                )
        ).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowOwnerToReadOwnWebsite() throws Exception {

        mockMvc.perform(
                        get(
                                "/api/v1/website/admin/{key}",
                                tenantA
                        ).with(tenantOwner(ownerA, tenantA))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(0));
    }

    @Test
    void shouldRejectCrossTenantRead() throws Exception {

        mockMvc.perform(
                get(
                        "/api/v1/website/admin/{key}",
                        tenantB
                ).with(tenantOwner(ownerA, tenantA))
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCrossTenantMutation() throws Exception {

        mockMvc.perform(
                put(
                        "/api/v1/website/admin/{key}/draft",
                        tenantB
                )
                        .with(tenantOwner(ownerA, tenantA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveRequest(
                                0,
                                "Tentativa indevida"
                        ))
        ).andExpect(status().isForbidden());

        assertEquals(
                0,
                website.getEditor(
                        WebsiteKey.tenant(tenantB)
                ).revision()
        );
    }

    @Test
    void shouldRejectTenantAccessToPlatformEditor()
            throws Exception {

        mockMvc.perform(
                get("/api/v1/website/admin/platform")
                        .with(tenantOwner(ownerA, tenantA))
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectForgedPlatformOwnerRole()
            throws Exception {

        mockMvc.perform(
                get("/api/v1/website/admin/platform")
                        .with(
                                jwt().jwt(token -> token
                                        .subject(ownerA.toString())
                                        .claim("context", "PLATFORM")
                                        .claim("role", "PLATFORM_OWNER")
                                ).authorities(
                                        new SimpleGrantedAuthority(
                                                "ROLE_PLATFORM_OWNER"
                                        )
                                )
                        )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldSaveAndPublishThroughAuthenticatedHttp()
            throws Exception {

        mockMvc.perform(
                        put(
                                "/api/v1/website/admin/{key}/draft",
                                tenantA
                        )
                                .with(tenantOwner(ownerA, tenantA))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(saveRequest(0, "Spa HTTP"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1));

        mockMvc.perform(
                        post(
                                "/api/v1/website/admin/{key}/publish",
                                tenantA
                        )
                                .with(tenantOwner(ownerA, tenantA))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "expectedRevision": 1
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedVersion").value(1));

        mockMvc.perform(
                        get(
                                "/api/v1/website/public/establishments/{slug}",
                                slugA
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.name").value("Spa HTTP"))
                .andExpect(jsonPath("$.bookingEnabled").value(false));
    }

    private int attemptSave(String name) {

        try {

            website.save(
                    WebsiteKey.tenant(tenantA),
                    0,
                    content(name, false),
                    ownerA
            );

            return 1;

        } catch (WebsiteException exception) {

            assertEquals(
                    WebsiteUseCase.FailureReason.REVISION_CONFLICT,
                    exception.reason()
            );

            return 0;
        }
    }

    private WebsiteUseCase.EditorState saveAndPublish(
            UUID tenantId,
            UUID actor,
            String name,
            boolean listed
    ) {

        WebsiteKey key = WebsiteKey.tenant(tenantId);

        var saved = website.save(
                key,
                0,
                content(name, listed),
                actor
        );

        return website.publish(
                key,
                saved.revision(),
                actor
        );
    }

    private WebsiteContent content(
            String name,
            boolean listed
    ) {

        return new WebsiteContent(
                name,
                "Bem-estar e cuidado",
                "Estabelecimento de homologação.",
                null,
                WebsiteContent.Theme.defaults(),
                new WebsiteContent.Hero(
                        name,
                        "Conheça nossos serviços",
                        null,
                        "Agendar",
                        WebsiteContent.Action.BOOK
                ),
                new WebsiteContent.Contact(null, null),
                "Sao Paulo",
                "SP",
                EstablishmentSegment.SPA,
                listed,
                List.of(
                        new WebsiteContent.Section(
                                WebsiteContent.SectionType.ABOUT,
                                "Sobre",
                                "Conteúdo público.",
                                true,
                                List.of()
                        ),
                        new WebsiteContent.Section(
                                WebsiteContent.SectionType.GALLERY,
                                "Galeria interna",
                                "Conteúdo não exibido.",
                                false,
                                List.of()
                        )
                )
        );
    }

    private String saveRequest(
            long revision,
            String name
    ) {

        return mapper.writeValueAsString(
                Map.of(
                        "expectedRevision",
                        revision,
                        "content",
                        content(name, true)
                )
        );
    }

    private UUID createMember(
            UUID tenantId,
            String role
    ) {

        UUID userId = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO public.users (
                            id,
                            email,
                            full_name,
                            password_hash,
                            status,
                            email_verified_at
                        )
                        VALUES (
                            ?,
                            ?,
                            'Teste CMS',
                            'fixture-not-used-for-login',
                            'ACTIVE',
                            now()
                        )
                        """,
                userId,
                userId + "@example.com"
        );

        jdbc.update(
                """
                        INSERT INTO public.tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, ?, 'ACTIVE')
                        """,
                tenantId,
                userId,
                role
        );

        jdbc.update(
                """
                        INSERT INTO public.tenant_access_assignments (
                            tenant_id,
                            user_id,
                            role_id
                        )
                        SELECT ?, ?, id
                        FROM public.access_roles
                        WHERE tenant_id = ?
                          AND code = ?
                        """,
                tenantId,
                userId,
                tenantId,
                role
        );

        return userId;
    }

    private RequestPostProcessor tenantOwner(
            UUID userId,
            UUID tenantId
    ) {

        return jwt().jwt(token -> token
                        .subject(userId.toString())
                        .claim("context", "TENANT")
                        .claim("role", "TENANT_OWNER")
                        .claim("tenant_id", tenantId.toString())
                )
                .authorities(
                        new SimpleGrantedAuthority(
                                "ROLE_TENANT_OWNER"
                        )
                );
    }
}
