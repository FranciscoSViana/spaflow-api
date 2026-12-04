package com.spaflow.service.adapter.in.web;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicCatalogVisibilityHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    // =========================================================
    // SERVIÇOS
    // =========================================================

    @Test
    void publishedServiceMustAppearInPublicCatalog()
            throws Exception {

        assertPublicServiceVisible(tenantA);
    }

    @Test
    void unpublishedServiceMustDisappearFromPublicCatalog()
            throws Exception {

        assertPublicServiceVisible(tenantA);

        changeServiceVisibility(tenantA, false);

        assertPublicServiceHidden(tenantA);
        assertPublicProfessionalHidden(tenantA);

        assertThat(serviceVisible(tenantA)).isFalse();
    }

    @Test
    void inactivePublishedServiceMustRemainHidden()
            throws Exception {

        assertPublicServiceVisible(tenantA);

        changeServiceStatus(tenantA, "INACTIVE");

        assertPublicServiceHidden(tenantA);
        assertPublicProfessionalHidden(tenantA);

        // Inativar não deve alterar a publicação persistida.
        assertThat(serviceVisible(tenantA)).isTrue();
    }

    @Test
    void republishedServiceMustReturnToPublicCatalog()
            throws Exception {

        changeServiceVisibility(tenantA, false);

        assertPublicServiceHidden(tenantA);
        assertPublicProfessionalHidden(tenantA);

        changeServiceVisibility(tenantA, true);

        assertPublicServiceVisible(tenantA);
        assertPublicProfessionalVisible(tenantA);
    }

    @Test
    void reactivatedPublishedServiceMustReturnToPublicCatalog()
            throws Exception {

        changeServiceStatus(tenantA, "INACTIVE");

        assertPublicServiceHidden(tenantA);

        changeServiceStatus(tenantA, "ACTIVE");

        assertPublicServiceVisible(tenantA);
        assertPublicProfessionalVisible(tenantA);
    }

    @Test
    void reactivatedUnpublishedServiceMustRemainHidden()
            throws Exception {

        changeServiceVisibility(tenantA, false);

        changeServiceStatus(tenantA, "INACTIVE");
        changeServiceStatus(tenantA, "ACTIVE");

        assertPublicServiceHidden(tenantA);
        assertPublicProfessionalHidden(tenantA);

        assertThat(serviceVisible(tenantA)).isFalse();
    }

    // =========================================================
    // PROFISSIONAIS
    // =========================================================

    @Test
    void publishedProfessionalMustAppearInPublicCatalog()
            throws Exception {

        assertPublicProfessionalVisible(tenantA);
    }

    @Test
    void unpublishedProfessionalMustDisappearFromPublicCatalog()
            throws Exception {

        assertPublicProfessionalVisible(tenantA);

        changeProfessionalVisibility(tenantA, false);

        assertPublicProfessionalHidden(tenantA);

        // O serviço continua publicado.
        assertPublicServiceVisible(tenantA);

        assertThat(professionalVisible(tenantA)).isFalse();
    }

    @Test
    void inactivePublishedProfessionalMustRemainHidden()
            throws Exception {

        changeProfessionalStatus(tenantA, "INACTIVE");

        assertPublicProfessionalHidden(tenantA);

        assertThat(professionalVisible(tenantA)).isTrue();
    }

    @Test
    void republishedProfessionalMustReturnToPublicCatalog()
            throws Exception {

        changeProfessionalVisibility(tenantA, false);

        assertPublicProfessionalHidden(tenantA);

        changeProfessionalVisibility(tenantA, true);

        assertPublicProfessionalVisible(tenantA);
    }

    @Test
    void reactivatedPublishedProfessionalMustReturnToPublicCatalog()
            throws Exception {

        changeProfessionalStatus(tenantA, "INACTIVE");

        assertPublicProfessionalHidden(tenantA);

        changeProfessionalStatus(tenantA, "ACTIVE");

        assertPublicProfessionalVisible(tenantA);
    }

    @Test
    void reactivatedUnpublishedProfessionalMustRemainHidden()
            throws Exception {

        changeProfessionalVisibility(tenantA, false);

        changeProfessionalStatus(tenantA, "INACTIVE");
        changeProfessionalStatus(tenantA, "ACTIVE");

        assertPublicProfessionalHidden(tenantA);

        assertThat(professionalVisible(tenantA)).isFalse();
    }

    // =========================================================
    // CATEGORIAS E ASSOCIAÇÕES
    // =========================================================

    @Test
    void inactiveCategoryMustHideServiceAndProfessional()
            throws Exception {

        assertPublicServiceVisible(tenantA);
        assertPublicProfessionalVisible(tenantA);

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

        assertPublicServiceHidden(tenantA);
        assertPublicProfessionalHidden(tenantA);

        assertThat(serviceVisible(tenantA)).isTrue();
        assertThat(professionalVisible(tenantA)).isTrue();
    }

    @Test
    void removedAssociationMustHideProfessional()
            throws Exception {

        assertPublicProfessionalVisible(tenantA);

        mvc.perform(
                delete(
                        "/api/v1/professionals/{id}/services/{serviceId}",
                        tenantA.professionalId(),
                        tenantA.serviceId()
                ).with(managerIdentity())
        ).andExpect(status().isNoContent());

        assertPublicProfessionalHidden(tenantA);

        // O serviço não é automaticamente despublicado.
        assertPublicServiceVisible(tenantA);
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void serviceUnpublicationMustNotAffectAnotherTenant()
            throws Exception {

        assertPublicServiceVisible(tenantA);
        assertPublicServiceVisible(tenantB);

        changeServiceVisibility(tenantA, false);

        assertPublicServiceHidden(tenantA);
        assertPublicServiceVisible(tenantB);
        assertPublicProfessionalVisible(tenantB);
    }

    @Test
    void professionalUnpublicationMustNotAffectAnotherTenant()
            throws Exception {

        assertPublicProfessionalVisible(tenantA);
        assertPublicProfessionalVisible(tenantB);

        changeProfessionalVisibility(tenantA, false);

        assertPublicProfessionalHidden(tenantA);
        assertPublicProfessionalVisible(tenantB);
        assertPublicServiceVisible(tenantB);
    }

    @Test
    void publicCatalogMustNotExposeAnotherTenantServices()
            throws Exception {

        mvc.perform(
                        get("/api/v1/public/{slug}/services",
                                tenantA.slug())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(tenantA.serviceId().toString()));
    }

    @Test
    void publicCatalogMustNotExposeForeignServiceProfessionals()
            throws Exception {

        mvc.perform(
                        get("/api/v1/public/{slug}/professionals",
                                tenantA.slug())
                                .param(
                                        "serviceId",
                                        tenantB.serviceId().toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // =========================================================
    // PRESERVAÇÃO DA ESTRUTURA OPERACIONAL
    // =========================================================

    @Test
    void unpublicationMustPreserveWeeklyHoursAndAssociation()
            throws Exception {

        long hoursBefore = countWeeklyHours(tenantA);
        long associationsBefore = countAssociations(tenantA);

        assertThat(hoursBefore).isEqualTo(2);
        assertThat(associationsBefore).isEqualTo(1);

        changeProfessionalVisibility(tenantA, false);
        changeServiceVisibility(tenantA, false);

        assertThat(countWeeklyHours(tenantA))
                .isEqualTo(hoursBefore);

        assertThat(countAssociations(tenantA))
                .isEqualTo(associationsBefore);

        assertPublicServiceHidden(tenantA);
        assertPublicProfessionalHidden(tenantA);

        changeProfessionalVisibility(tenantA, true);
        changeServiceVisibility(tenantA, true);

        assertPublicServiceVisible(tenantA);
        assertPublicProfessionalVisible(tenantA);
    }

    // =========================================================
    // HELPERS - OPERAÇÕES ADMINISTRATIVAS
    // =========================================================

    private void changeServiceVisibility(
            Fixture fixture,
            boolean visible
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/visibility",
                                fixture.serviceId()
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
    }

    private void changeProfessionalVisibility(
            Fixture fixture,
            boolean visible
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/visibility",
                                fixture.professionalId()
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
    }

    private void changeServiceStatus(
            Fixture fixture,
            String statusValue
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/status",
                                fixture.serviceId()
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
            Fixture fixture,
            String statusValue
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/status",
                                fixture.professionalId()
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

    // =========================================================
    // HELPERS - CONSULTAS PÚBLICAS
    // =========================================================

    private void assertPublicServiceVisible(
            Fixture fixture
    ) throws Exception {

        mvc.perform(
                        get("/api/v1/public/{slug}/services",
                                fixture.slug())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(fixture.serviceId().toString()));
    }

    private void assertPublicServiceHidden(
            Fixture fixture
    ) throws Exception {

        mvc.perform(
                        get("/api/v1/public/{slug}/services",
                                fixture.slug())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    private void assertPublicProfessionalVisible(
            Fixture fixture
    ) throws Exception {

        mvc.perform(
                        get("/api/v1/public/{slug}/professionals",
                                fixture.slug())
                                .param(
                                        "serviceId",
                                        fixture.serviceId().toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(fixture.professionalId().toString()));
    }

    private void assertPublicProfessionalHidden(
            Fixture fixture
    ) throws Exception {

        mvc.perform(
                        get("/api/v1/public/{slug}/professionals",
                                fixture.slug())
                                .param(
                                        "serviceId",
                                        fixture.serviceId().toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // =========================================================
    // HELPERS - INTEGRIDADE DO BANCO
    // =========================================================

    private long countWeeklyHours(Fixture fixture) {

        Long count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM availability_weekly_hours
                         WHERE tenant_id = ?
                        """,
                Long.class,
                fixture.tenantId()
        );

        return count == null ? 0 : count;
    }

    private long countAssociations(Fixture fixture) {

        Long count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM professional_services
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND service_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        return count == null ? 0 : count;
    }
}
