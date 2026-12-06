package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcAvailabilityBlocksIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private JdbcAvailabilityRepositoryAdapter adapter;

    private Fixture tenantA;

    private Fixture tenantB;

    private UUID anotherProfessionalA;

    private Instant from;

    private Instant to;

    // =====================================================
    // PREPARACAO
    // =====================================================

    @BeforeEach
    void setUp() {

        tenantA = createFixture();

        tenantB = createFixture();

        anotherProfessionalA = createProfessional(
                tenantA.tenantId()
        );

        from = tenantA.start();

        to = from.plus(4, ChronoUnit.HOURS);
    }

    // =====================================================
    // BLOCK-01
    // =====================================================

    @Test
    void shouldReturnEmptyWhenSpaHasNoBlocks() {

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                null,
                from,
                to
        );

        assertThat(result).isEmpty();
    }

    // =====================================================
    // BLOCK-02
    // =====================================================

    @Test
    void shouldReturnEmptyWhenProfessionalHasNoBlocks() {

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from,
                to
        );

        assertThat(result).isEmpty();
    }

    // =====================================================
    // BLOCK-03
    // =====================================================

    @Test
    void shouldReturnSpaBlockWithoutProfessional() {

        TimeBlock expected = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1800),
                "Bloqueio geral"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                null,
                from,
                to
        );

        assertThat(result)
                .containsExactly(expected);

        assertThat(result.getFirst().professionalId())
                .isNull();
    }

    // =====================================================
    // BLOCK-04
    // =====================================================

    @Test
    void shouldExcludeProfessionalBlocksFromSpaQuery() {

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

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                null,
                from,
                to
        );

        assertThat(result)
                .containsExactly(spaBlock)
                .doesNotContain(professionalBlock);
    }

    // =====================================================
    // BLOCK-05
    // =====================================================

    @Test
    void shouldIncludeSpaBlockInProfessionalQuery() {

        TimeBlock spaBlock = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1800),
                "Manutencao geral"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from,
                to
        );

        assertThat(result)
                .containsExactly(spaBlock);
    }

    // =====================================================
    // BLOCK-06
    // =====================================================

    @Test
    void shouldIncludeOwnProfessionalBlock() {

        TimeBlock professionalBlock = persistBlock(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from.plusSeconds(600),
                from.plusSeconds(1800),
                "Indisponibilidade individual"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from,
                to
        );

        assertThat(result)
                .containsExactly(professionalBlock);

        assertThat(result.getFirst().professionalId())
                .isEqualTo(tenantA.professionalId());
    }

    // =====================================================
    // BLOCK-07
    // =====================================================

    @Test
    void shouldExcludeBlocksFromAnotherProfessional() {

        TimeBlock spaBlock = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Bloqueio geral"
        );

        TimeBlock ownBlock = persistBlock(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from.plusSeconds(1800),
                from.plusSeconds(2400),
                "Bloqueio proprio"
        );

        TimeBlock anotherBlock = persistBlock(
                tenantA.tenantId(),
                anotherProfessionalA,
                from.plusSeconds(3000),
                from.plusSeconds(3600),
                "Outro profissional"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from,
                to
        );

        assertThat(result)
                .containsExactly(spaBlock, ownBlock)
                .doesNotContain(anotherBlock);
    }

    // =====================================================
    // BLOCK-08
    // =====================================================

    @Test
    void shouldExcludeAnotherTenantFromSpaQuery() {

        TimeBlock ownBlock = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Bloqueio tenant A"
        );

        TimeBlock foreignBlock = persistBlock(
                tenantB.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Bloqueio tenant B"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                null,
                from,
                to
        );

        assertThat(result)
                .containsExactly(ownBlock)
                .doesNotContain(foreignBlock);

        assertThat(result)
                .allSatisfy(block ->
                        assertThat(block.tenantId())
                                .isEqualTo(tenantA.tenantId())
                );
    }

    // =====================================================
    // BLOCK-09
    // =====================================================

    @Test
    void shouldExcludeAnotherTenantFromProfessionalQuery() {

        TimeBlock ownSpaBlock = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Spa A"
        );

        TimeBlock ownProfessionalBlock = persistBlock(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from.plusSeconds(1800),
                from.plusSeconds(2400),
                "Profissional A"
        );

        TimeBlock foreignSpaBlock = persistBlock(
                tenantB.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Spa B"
        );

        TimeBlock foreignProfessionalBlock = persistBlock(
                tenantB.tenantId(),
                tenantB.professionalId(),
                from.plusSeconds(1800),
                from.plusSeconds(2400),
                "Profissional B"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from,
                to
        );

        assertThat(result)
                .containsExactly(
                        ownSpaBlock,
                        ownProfessionalBlock
                )
                .doesNotContain(
                        foreignSpaBlock,
                        foreignProfessionalBlock
                );

        assertThat(result)
                .allSatisfy(block ->
                        assertThat(block.tenantId())
                                .isEqualTo(tenantA.tenantId())
                );
    }

    // =====================================================
    // BLOCK-10
    // =====================================================

    @Test
    void shouldExcludeBlockBeforeRequestedInterval() {

        persistBlock(
                tenantA.tenantId(),
                null,
                from.minusSeconds(3600),
                from.minusSeconds(1800),
                "Bloqueio anterior"
        );

        assertThat(
                adapter.blocks(
                        tenantA.tenantId(),
                        null,
                        from,
                        to
                )
        ).isEmpty();
    }

    // =====================================================
    // BLOCK-11
    // =====================================================

    @Test
    void shouldExcludeBlockAfterRequestedInterval() {

        persistBlock(
                tenantA.tenantId(),
                null,
                to.plusSeconds(1800),
                to.plusSeconds(3600),
                "Bloqueio posterior"
        );

        assertThat(
                adapter.blocks(
                        tenantA.tenantId(),
                        null,
                        from,
                        to
                )
        ).isEmpty();
    }

    // =====================================================
    // BLOCK-12
    // =====================================================

    @Test
    void shouldExcludeBlockEndingExactlyAtRequestedStart() {

        persistBlock(
                tenantA.tenantId(),
                null,
                from.minusSeconds(3600),
                from,
                "Limite inicial"
        );

        assertThat(
                adapter.blocks(
                        tenantA.tenantId(),
                        null,
                        from,
                        to
                )
        ).isEmpty();
    }

    // =====================================================
    // BLOCK-13
    // =====================================================

    @Test
    void shouldExcludeBlockStartingExactlyAtRequestedEnd() {

        persistBlock(
                tenantA.tenantId(),
                null,
                to,
                to.plusSeconds(3600),
                "Limite final"
        );

        assertThat(
                adapter.blocks(
                        tenantA.tenantId(),
                        null,
                        from,
                        to
                )
        ).isEmpty();
    }

    // =====================================================
    // BLOCK-14
    // =====================================================

    @Test
    void shouldIncludePartiallyOverlappingBlocks() {

        TimeBlock initialOverlap = persistBlock(
                tenantA.tenantId(),
                null,
                from.minusSeconds(1800),
                from.plusSeconds(1800),
                "Sobreposicao inicial"
        );

        TimeBlock internalBlock = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(3600),
                from.plusSeconds(5400),
                "Bloqueio interno"
        );

        TimeBlock finalOverlap = persistBlock(
                tenantA.tenantId(),
                null,
                to.minusSeconds(1800),
                to.plusSeconds(1800),
                "Sobreposicao final"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                null,
                from,
                to
        );

        assertThat(result)
                .containsExactly(
                        initialOverlap,
                        internalBlock,
                        finalOverlap
                );
    }

    // =====================================================
    // BLOCK-15
    // =====================================================

    @Test
    void shouldReturnBlocksOrderedByStartTime() {

        // Persistir fora da ordem cronologica.

        TimeBlock third = persistBlock(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from.plusSeconds(7200),
                from.plusSeconds(7800),
                "Terceiro"
        );

        TimeBlock first = persistBlock(
                tenantA.tenantId(),
                null,
                from.plusSeconds(600),
                from.plusSeconds(1200),
                "Primeiro"
        );

        TimeBlock second = persistBlock(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from.plusSeconds(3600),
                from.plusSeconds(4200),
                "Segundo"
        );

        List<TimeBlock> result = adapter.blocks(
                tenantA.tenantId(),
                tenantA.professionalId(),
                from,
                to
        );

        assertThat(result)
                .containsExactly(first, second, third);

        assertThat(result)
                .extracting(TimeBlock::start)
                .isSorted();
    }

    // =====================================================
    // FIXTURES AUXILIARES
    // =====================================================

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

    private UUID createProfessional(UUID tenantId) {

        UUID professionalId = UUID.randomUUID();

        Timestamp now = Timestamp.from(Instant.now());

        int affectedRows = jdbc.update(
                """
                        INSERT INTO professionals (
                            id,
                            tenant_id,
                            full_name,
                            status,
                            public_visible,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, 'ACTIVE', TRUE, ?, ?
                        )
                        """,
                professionalId,
                tenantId,
                "Profissional adicional de teste",
                now,
                now
        );

        assertThat(affectedRows).isEqualTo(1);

        return professionalId;
    }
}
