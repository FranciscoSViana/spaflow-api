package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.adapter.out.persistence.JdbcAvailabilityRepositoryAdapter;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AvailabilityBlocksHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE = "/api/v1/availability/blocks";

    private static final String READ_PERMISSION = "tenant.availability.read";

    @Autowired
    private JdbcAvailabilityRepositoryAdapter adapter;

    private Instant from;

    private Instant to;
    @Autowired
    private MockMvc mockMvc;

    // =====================================================
    // PREPARACAO
    // =====================================================

    @BeforeEach
    void initializeAvailabilitySecurity() {

        grantPermission(
                managerA,
                tenantA.tenantId(),
                READ_PERMISSION
        );

        grantPermission(
                managerB,
                tenantB.tenantId(),
                READ_PERMISSION
        );

        from = tenantA.start();

        to = from.plusSeconds(14400);
    }

    // =====================================================
    // HTTP-01
    // =====================================================

    @Test
    void shouldReturnEmptySpaBlocksWithoutProfessional()
            throws Exception {

        mockMvc.perform(
                        query()
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // =====================================================
    // HTTP-02
    // =====================================================

    @Test
    void shouldReturnOnlySpaBlocksWhenProfessionalIsAbsent()
            throws Exception {

        TimeBlock spaBlock = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Bloqueio geral"
        );

        persistBlock(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from.plusSeconds(1800),
                from.plusSeconds(2400),
                "Bloqueio individual"
        );

        mockMvc.perform(
                        query()
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(spaBlock.id().toString()))
                .andExpect(jsonPath("$[0].tenantId")
                        .value(tenantA.tenantId().toString()))
                .andExpect(jsonPath("$[0].professionalId")
                        .doesNotExist())
                .andExpect(jsonPath("$[0].reason")
                        .value("Bloqueio geral"));
    }

    // =====================================================
    // HTTP-03
    // =====================================================

    @Test
    void shouldReturnSpaAndOwnProfessionalBlocks()
            throws Exception {

        TimeBlock spaBlock = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Bloqueio geral"
        );

        TimeBlock professionalBlock = persistBlock(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from.plusSeconds(1800),
                from.plusSeconds(2400),
                "Bloqueio individual"
        );

        mockMvc.perform(
                        query()
                                .param(
                                        "professionalId",
                                        tenantA.professionalId()
                                                .toString()
                                )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id")
                        .value(spaBlock.id().toString()))
                .andExpect(jsonPath("$[1].id")
                        .value(professionalBlock.id().toString()))
                .andExpect(jsonPath("$[1].professionalId")
                        .value(
                                tenantA.professionalId().toString()
                        ));
    }

    // =====================================================
    // HTTP-04
    // =====================================================

    @Test
    void shouldIsolateSpaBlocksBetweenTenants()
            throws Exception {

        TimeBlock blockA = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Bloqueio A"
        );

        TimeBlock blockB = persistBlock(
                tenantB.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Bloqueio B"
        );

        mockMvc.perform(
                        query()
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(blockA.id().toString()))
                .andExpect(jsonPath("$[0].tenantId")
                        .value(tenantA.tenantId().toString()));

        mockMvc.perform(
                        query()
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(blockB.id().toString()))
                .andExpect(jsonPath("$[0].tenantId")
                        .value(tenantB.tenantId().toString()));
    }

    // =====================================================
    // HTTP-05
    // =====================================================

    @Test
    void shouldRejectTenantAQueryingProfessionalB()
            throws Exception {

        mockMvc.perform(
                        query()
                                .param(
                                        "professionalId",
                                        tenantB.professionalId()
                                                .toString()
                                )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // HTTP-06
    // =====================================================

    @Test
    void shouldRejectTenantBQueryingProfessionalA()
            throws Exception {

        mockMvc.perform(
                        query()
                                .param(
                                        "professionalId",
                                        tenantA.professionalId()
                                                .toString()
                                )
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // HTTP-07
    // =====================================================

    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mockMvc.perform(query())
                .andExpect(status().isUnauthorized());
    }

    // =====================================================
    // HTTP-08
    // =====================================================

    @Test
    void shouldRejectUserWithoutAvailabilityReadPermission()
            throws Exception {

        UUID deniedUser = createUser(
                tenantA.tenantId()
        );

        jdbc.update(
                """
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, 'DENY')
                        """,
                deniedUser,
                tenantA.tenantId(),
                READ_PERMISSION
        );

        mockMvc.perform(
                        query()
                                .with(identity(
                                        deniedUser,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // HTTP-09
    // =====================================================

    @Test
    void shouldRejectInvertedInterval()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .param("from", to.toString())
                                .param("to", from.toString())
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // HTTP-10
    // =====================================================

    @Test
    void shouldRejectZeroLengthInterval()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .param("from", from.toString())
                                .param("to", from.toString())
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // HTTP-11
    // =====================================================

    @Test
    void shouldRejectMissingFromParameter()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .param("to", to.toString())
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // HTTP-12
    // =====================================================

    @Test
    void shouldRejectMissingToParameter()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .param("from", from.toString())
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // HTTP-13
    // =====================================================

    @Test
    void shouldRejectInvalidProfessionalUuid()
            throws Exception {

        mockMvc.perform(
                        query()
                                .param(
                                        "professionalId",
                                        "invalid-uuid"
                                )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // HTTP-14
    // =====================================================

    @Test
    void shouldRejectInvalidDateParameter()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .param("from", "invalid-date")
                                .param("to", to.toString())
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    // =====================================================
    // METODOS AUXILIARES
    // =====================================================

    private MockHttpServletRequestBuilder query() {

        return get(BASE)
                .param("from", from.toString())
                .param("to", to.toString());
    }

    private TimeBlock persistBlock(
            UUID tenantId,
            UUID professionalId,
            Instant start,
            Instant end,
            String reason
    ) {

        TimeBlock block = new TimeBlock(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                start,
                end,
                reason
        );

        adapter.saveBlock(block);

        return block;
    }
}
