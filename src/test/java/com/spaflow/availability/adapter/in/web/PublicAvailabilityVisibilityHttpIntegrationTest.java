package com.spaflow.availability.adapter.in.web;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PublicAvailabilityVisibilityHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE = "/api/v1/public/{slug}/availability";

    private static final String UNAVAILABLE_MESSAGE = "Serviço ou profissional indisponível.";

    // =====================================================
    // DISP-01: RECURSOS ATIVOS E PUBLICADOS
    // =====================================================

    @Test
    void publishedServiceAndProfessionalMustExposeAvailability() throws Exception {

        assertThat(serviceVisible(tenantA)).isTrue();
        assertThat(professionalVisible(tenantA)).isTrue();

        assertAvailable(tenantA);
    }

    // =====================================================
    // DISP-02: SERVIÇO DESPUBLICADO
    // =====================================================

    @Test
    void unpublishedServiceMustRejectPublicAvailability()
            throws Exception {

        assertAvailable(tenantA);

        changeServiceVisibility(false);

        assertThat(serviceVisible(tenantA)).isFalse();
        assertThat(professionalVisible(tenantA)).isTrue();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-03: PROFISSIONAL DESPUBLICADO
    // =====================================================

    @Test
    void unpublishedProfessionalMustRejectPublicAvailability()
            throws Exception {

        assertAvailable(tenantA);

        changeProfessionalVisibility(false);

        assertThat(professionalVisible(tenantA)).isFalse();
        assertThat(serviceVisible(tenantA)).isTrue();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-04: AMBOS DESPUBLICADOS
    // =====================================================

    @Test
    void unpublishedServiceAndProfessionalMustRejectAvailability()
            throws Exception {

        assertAvailable(tenantA);

        changeServiceVisibility(false);
        changeProfessionalVisibility(false);

        assertThat(serviceVisible(tenantA)).isFalse();
        assertThat(professionalVisible(tenantA)).isFalse();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-05: SERVIÇO PUBLICADO E INATIVO
    // =====================================================

    @Test
    void inactivePublishedServiceMustRejectAvailability()
            throws Exception {

        assertAvailable(tenantA);

        changeServiceStatus("INACTIVE");

        // Inativação não altera a publicação persistida.
        assertThat(serviceVisible(tenantA)).isTrue();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-06: PROFISSIONAL PUBLICADO E INATIVO
    // =====================================================

    @Test
    void inactivePublishedProfessionalMustRejectAvailability()
            throws Exception {

        assertAvailable(tenantA);

        changeProfessionalStatus("INACTIVE");

        assertThat(professionalVisible(tenantA)).isTrue();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-07: CATEGORIA INATIVA
    // =====================================================

    @Test
    void inactiveCategoryMustRejectPublicAvailability()
            throws Exception {

        assertAvailable(tenantA);

        int updated = jdbc.update("""
                        UPDATE service_categories
                           SET active = FALSE
                         WHERE tenant_id = ?
                           AND id = (
                               SELECT category_id
                                 FROM spa_services
                                WHERE tenant_id = ?
                                  AND id = ?
                           )
                        """,
                tenantA.tenantId(),
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(updated).isEqualTo(1);

        // A categoria não altera as flags de publicação.
        assertThat(serviceVisible(tenantA)).isTrue();
        assertThat(professionalVisible(tenantA)).isTrue();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-08: ASSOCIAÇÃO REMOVIDA
    // =====================================================

    @Test
    void removedAssociationMustRejectPublicAvailability()
            throws Exception {

        assertAvailable(tenantA);

        mvc.perform(
                delete(
                        "/api/v1/professionals/{id}/services/{serviceId}",
                        tenantA.professionalId(),
                        tenantA.serviceId()
                ).with(managerIdentity())
        ).andExpect(status().isNoContent());

        assertThat(serviceVisible(tenantA)).isTrue();
        assertThat(professionalVisible(tenantA)).isTrue();

        Long associations = jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM professional_services
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND service_id = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        );

        assertThat(associations).isZero();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-09: REPUBLICAÇÃO DO SERVIÇO
    // =====================================================

    @Test
    void republishedServiceMustRestoreOriginalAvailability()
            throws Exception {

        List<SlotSnapshot> before =
                assertAvailable(tenantA);

        changeServiceVisibility(false);

        assertUnavailable(tenantA);

        changeServiceVisibility(true);

        List<SlotSnapshot> after =
                assertAvailable(tenantA);

        assertThat(after).containsExactlyElementsOf(before);
    }

    // =====================================================
    // DISP-10: REPUBLICAÇÃO DO PROFISSIONAL
    // =====================================================

    @Test
    void republishedProfessionalMustRestoreOriginalAvailability()
            throws Exception {

        List<SlotSnapshot> before =
                assertAvailable(tenantA);

        changeProfessionalVisibility(false);

        assertUnavailable(tenantA);

        changeProfessionalVisibility(true);

        List<SlotSnapshot> after =
                assertAvailable(tenantA);

        assertThat(after).containsExactlyElementsOf(before);
    }

    // =====================================================
    // DISP-11: SERVIÇO REATIVADO E NÃO PUBLICADO
    // =====================================================

    @Test
    void reactivatedUnpublishedServiceMustRemainUnavailable()
            throws Exception {

        assertAvailable(tenantA);

        changeServiceVisibility(false);
        changeServiceStatus("INACTIVE");
        changeServiceStatus("ACTIVE");

        assertThat(serviceVisible(tenantA)).isFalse();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-12: PROFISSIONAL REATIVADO E NÃO PUBLICADO
    // =====================================================

    @Test
    void reactivatedUnpublishedProfessionalMustRemainUnavailable()
            throws Exception {

        assertAvailable(tenantA);

        changeProfessionalVisibility(false);
        changeProfessionalStatus("INACTIVE");
        changeProfessionalStatus("ACTIVE");

        assertThat(professionalVisible(tenantA)).isFalse();

        assertUnavailable(tenantA);
    }

    // =====================================================
    // DISP-13: SERVIÇO DE OUTRO TENANT
    // =====================================================

    @Test
    void foreignServiceMustNotExposeAvailability()
            throws Exception {

        assertAvailable(tenantA);
        assertAvailable(tenantB);

        assertUnavailable(
                tenantA,
                tenantB.serviceId(),
                tenantA.professionalId()
        );
    }

    // =====================================================
    // DISP-14: PROFISSIONAL DE OUTRO TENANT
    // =====================================================

    @Test
    void foreignProfessionalMustNotExposeAvailability()
            throws Exception {

        assertAvailable(tenantA);
        assertAvailable(tenantB);

        assertUnavailable(
                tenantA,
                tenantA.serviceId(),
                tenantB.professionalId()
        );
    }

    // =====================================================
    // DISP-15: AMBOS DE OUTRO TENANT
    // =====================================================

    @Test
    void foreignServiceAndProfessionalMustNotExposeAvailability()
            throws Exception {

        assertAvailable(tenantA);
        assertAvailable(tenantB);

        assertUnavailable(
                tenantA,
                tenantB.serviceId(),
                tenantB.professionalId()
        );
    }

    // =====================================================
    // DISP-16: SERVIÇO INEXISTENTE
    // =====================================================

    @Test
    void unknownServiceMustNotExposeAvailability()
            throws Exception {

        assertAvailable(tenantA);

        assertUnavailable(
                tenantA,
                UUID.randomUUID(),
                tenantA.professionalId()
        );
    }

    // =====================================================
    // DISP-17: PROFISSIONAL INEXISTENTE
    // =====================================================

    @Test
    void unknownProfessionalMustNotExposeAvailability()
            throws Exception {

        assertAvailable(tenantA);

        assertUnavailable(
                tenantA,
                tenantA.serviceId(),
                UUID.randomUUID()
        );
    }

    // =====================================================
    // DISP-18: INDEPENDÊNCIA ENTRE TENANTS
    // =====================================================

    @Test
    void unpublicationMustNotAffectAnotherTenantAvailability()
            throws Exception {

        List<SlotSnapshot> beforeA =
                assertAvailable(tenantA);

        List<SlotSnapshot> beforeB =
                assertAvailable(tenantB);

        changeServiceVisibility(false);

        assertUnavailable(tenantA);

        assertThat(assertAvailable(tenantB))
                .containsExactlyElementsOf(beforeB);

        changeServiceVisibility(true);

        assertThat(assertAvailable(tenantA))
                .containsExactlyElementsOf(beforeA);

        changeProfessionalVisibility(false);

        assertUnavailable(tenantA);

        assertThat(assertAvailable(tenantB))
                .containsExactlyElementsOf(beforeB);

        changeProfessionalVisibility(true);

        assertThat(assertAvailable(tenantA))
                .containsExactlyElementsOf(beforeA);

        assertThat(assertAvailable(tenantB))
                .containsExactlyElementsOf(beforeB);
    }

    // =====================================================
    // HELPERS - OPERAÇÕES ADMINISTRATIVAS
    // =====================================================

    private void changeServiceVisibility(
            boolean visible
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/visibility",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "publicVisible": %s
                                        }
                                        """.formatted(visible))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible")
                        .value(visible));

        assertThat(serviceVisible(tenantA))
                .isEqualTo(visible);
    }

    private void changeProfessionalVisibility(
            boolean visible
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/visibility",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "publicVisible": %s
                                        }
                                        """.formatted(visible))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible")
                        .value(visible));

        assertThat(professionalVisible(tenantA))
                .isEqualTo(visible);
    }

    private void changeServiceStatus(
            String statusValue
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/status",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "status": "%s"
                                        }
                                        """.formatted(statusValue))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value(statusValue));
    }

    private void changeProfessionalStatus(
            String statusValue
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/status",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "status": "%s"
                                        }
                                        """.formatted(statusValue))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value(statusValue));
    }

    // =====================================================
    // HELPERS - CONSULTA PÚBLICA
    // =====================================================

    private ResultActions requestAvailability(
            Fixture fixture,
            UUID serviceId,
            UUID professionalId
    ) throws Exception {

        return mvc.perform(
                get(BASE, fixture.slug())
                        .param(
                                "serviceId",
                                serviceId.toString()
                        )
                        .param(
                                "professionalId",
                                professionalId.toString()
                        )
                        .param(
                                "date",
                                fixture.start()
                                        .atZone(ZONE)
                                        .toLocalDate()
                                        .toString()
                        )
                        .accept(MediaType.APPLICATION_JSON)
        );
    }

    private List<SlotSnapshot> assertAvailable(
            Fixture fixture
    ) throws Exception {

        String response = requestAvailability(
                fixture,
                fixture.serviceId(),
                fixture.professionalId()
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        var root = mapper.readTree(response);

        List<SlotSnapshot> slots = new ArrayList<>();

        for (var node : root) {

            Instant start = OffsetDateTime.parse(
                    node.get("start").stringValue()
            ).toInstant();

            Instant end = OffsetDateTime.parse(
                    node.get("end").stringValue()
            ).toInstant();

            slots.add(new SlotSnapshot(start, end));
        }

        assertThat(slots).isNotEmpty();

        // O horário preparado pela fixture deve estar disponível.
        assertThat(slots)
                .contains(
                        new SlotSnapshot(
                                fixture.start(),
                                fixture.start().plusSeconds(3600)
                        )
                );

        // A fixture possui serviço de 60 minutos.
        assertThat(slots).allSatisfy(slot -> {

            assertThat(slot.end())
                    .isAfter(slot.start());

            assertThat(
                    Duration.between(
                            slot.start(),
                            slot.end()
                    )
            ).isEqualTo(Duration.ofMinutes(60));

            assertThat(
                    slot.start()
                            .atZone(ZONE)
                            .toLocalDate()
            ).isEqualTo(
                    fixture.start()
                            .atZone(ZONE)
                            .toLocalDate()
            );
        });

        // Não deve existir duplicidade de horários.
        assertThat(
                slots.stream()
                        .map(SlotSnapshot::start)
                        .toList()
        ).doesNotHaveDuplicates();

        // A disponibilidade deve ser ordenada.
        assertThat(
                slots.stream()
                        .map(SlotSnapshot::start)
                        .toList()
        ).isSorted();

        return List.copyOf(slots);
    }

    private void assertUnavailable(
            Fixture fixture
    ) throws Exception {

        assertUnavailable(
                fixture,
                fixture.serviceId(),
                fixture.professionalId()
        );
    }

    private void assertUnavailable(
            Fixture fixture,
            UUID serviceId,
            UUID professionalId
    ) throws Exception {

        requestAvailability(
                fixture,
                serviceId,
                professionalId
        )
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON
                ))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail")
                        .value(UNAVAILABLE_MESSAGE))
                .andExpect(jsonPath("$.start").doesNotExist())
                .andExpect(jsonPath("$.end").doesNotExist())
                .andExpect(jsonPath("$.slots").doesNotExist());
    }

    private record SlotSnapshot(
            Instant start,
            Instant end
    ) {
    }
}
