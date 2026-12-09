package com.spaflow.availability.application.usecase;

import com.spaflow.availability.domain.exception.TimeBlockMutationConflictException;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.booking.support.OrderedScheduleConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.dashboard.application.port.out.OccupancyDashboardQueryPort;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class TimeBlockFinalIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    @Autowired
    private AvailabilityApplicationService availability;

    @Autowired
    private TimeBlockManagementService management;

    @Autowired
    private OccupancyDashboardQueryPort occupancy;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @Test
    void cancelledProfessionalBlockMustNotAffectDashboard() {

        Fixture fixture = createFixture();

        UUID actor = createOwner(fixture.tenantId());

        TimeBlock block = createBlock(
                fixture,
                fixture.professionalId()
        );

        var query = occupancyQuery(fixture);

        assertThat(occupancy.load(query).blocks())
                .hasSize(1);

        management.cancel(
                fixture.tenantId(),
                block.id(),
                actor
        );

        assertThat(occupancy.load(query).blocks())
                .isEmpty();

        assertThat(management.find(
                fixture.tenantId(),
                block.id()
        ).isCancelled()).isTrue();
    }

    @Test
    void cancelledSpaBlockMustNotAffectDashboard() {

        Fixture fixture = createFixture();

        UUID actor = createOwner(fixture.tenantId());

        TimeBlock block = createBlock(
                fixture,
                null
        );

        var query = occupancyQuery(fixture);

        assertThat(occupancy.load(query).blocks())
                .hasSize(1);

        management.cancel(
                fixture.tenantId(),
                block.id(),
                actor
        );

        assertThat(occupancy.load(query).blocks())
                .isEmpty();
    }

    @Test
    void cancellationMustPreserveOtherActiveBlocks() {

        Fixture fixture = createFixture();

        UUID actor = createOwner(fixture.tenantId());

        TimeBlock first = createBlock(
                fixture,
                fixture.professionalId()
        );

        TimeBlock second = availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start().plusSeconds(3600),
                fixture.start().plusSeconds(5400),
                "Segundo bloqueio"
        );

        var query = occupancyQuery(fixture);

        assertThat(occupancy.load(query).blocks())
                .hasSize(2);

        management.cancel(
                fixture.tenantId(),
                first.id(),
                actor
        );

        assertThat(occupancy.load(query).blocks())
                .hasSize(1);

        assertThat(management.find(
                fixture.tenantId(),
                second.id()
        ).isCancelled()).isFalse();
    }

    @Test
    void cancellationMustNotAffectAnotherTenant() {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        UUID actor = createOwner(tenantA.tenantId());

        TimeBlock blockA = createBlock(
                tenantA,
                tenantA.professionalId()
        );

        TimeBlock blockB = createBlock(
                tenantB,
                tenantB.professionalId()
        );

        management.cancel(
                tenantA.tenantId(),
                blockA.id(),
                actor
        );

        assertThat(
                occupancy.load(
                        occupancyQuery(tenantA)
                ).blocks()
        ).isEmpty();

        assertThat(
                occupancy.load(
                        occupancyQuery(tenantB)
                ).blocks()
        ).hasSize(1);

        assertThat(management.find(
                tenantB.tenantId(),
                blockB.id()
        ).isCancelled()).isFalse();
    }

    @Test
    void concurrentCancellationsMustPreserveFirstActor()
            throws Exception {

        Fixture fixture = createFixture();

        UUID firstActor = createOwner(
                fixture.tenantId()
        );

        UUID secondActor = createOwner(
                fixture.tenantId()
        );

        TimeBlock block = createBlock(
                fixture,
                fixture.professionalId()
        );

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,
                        () -> {
                            management.cancel(
                                    fixture.tenantId(),
                                    block.id(),
                                    firstActor
                            );

                            return management.find(
                                    fixture.tenantId(),
                                    block.id()
                            );
                        },
                        () -> {
                            management.cancel(
                                    fixture.tenantId(),
                                    block.id(),
                                    secondActor
                            );

                            return management.find(
                                    fixture.tenantId(),
                                    block.id()
                            );
                        }
                );

        assertThat(result.first().isCancelled())
                .isTrue();

        assertThat(result.second())
                .isEqualTo(result.first());

        TimeBlock persisted = management.find(
                fixture.tenantId(),
                block.id()
        );

        assertThat(persisted.cancelledBy())
                .isEqualTo(firstActor);

        assertThat(persisted.cancelledAt())
                .isNotNull();

        assertThat(countBlockRows(
                fixture.tenantId(),
                block.id()
        )).isEqualTo(1L);
    }

    @Test
    void cancellationCommittedFirstMustPreventUpdate()
            throws Exception {

        Fixture fixture = createFixture();

        UUID actor = createOwner(
                fixture.tenantId()
        );

        TimeBlock block = createBlock(
                fixture,
                fixture.professionalId()
        );

        Instant newStart =
                fixture.start().plusSeconds(7200);

        Instant newEnd =
                newStart.plusSeconds(3600);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,
                        () -> {
                            management.cancel(
                                    fixture.tenantId(),
                                    block.id(),
                                    actor
                            );

                            return management.find(
                                    fixture.tenantId(),
                                    block.id()
                            );
                        },
                        () -> catchThrowable(
                                () -> management.update(
                                        fixture.tenantId(),
                                        block.id(),
                                        newStart,
                                        newEnd,
                                        "Alteração concorrente"
                                )
                        )
                );

        assertThat(result.first().isCancelled())
                .isTrue();

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        TimeBlockMutationConflictException.class,
                        exception -> assertThat(
                                exception.reason()
                        ).isEqualTo(
                                TimeBlockMutationConflictException
                                        .Reason.ALREADY_CANCELLED
                        )
                );

        TimeBlock persisted = management.find(
                fixture.tenantId(),
                block.id()
        );

        assertThat(persisted.start())
                .isEqualTo(block.start());

        assertThat(persisted.end())
                .isEqualTo(block.end());

        assertThat(persisted.cancelledBy())
                .isEqualTo(actor);
    }

    @Test
    void updateCommittedFirstMustBePreservedByCancellation()
            throws Exception {

        Fixture fixture = createFixture();

        UUID actor = createOwner(
                fixture.tenantId()
        );

        TimeBlock block = createBlock(
                fixture,
                fixture.professionalId()
        );

        Instant newStart =
                fixture.start().plusSeconds(7200);

        Instant newEnd =
                newStart.plusSeconds(3600);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,
                        () -> management.update(
                                fixture.tenantId(),
                                block.id(),
                                newStart,
                                newEnd,
                                "Período atualizado"
                        ),
                        () -> {
                            management.cancel(
                                    fixture.tenantId(),
                                    block.id(),
                                    actor
                            );

                            return management.find(
                                    fixture.tenantId(),
                                    block.id()
                            );
                        }
                );

        assertThat(result.first().start())
                .isEqualTo(newStart);

        assertThat(result.second().isCancelled())
                .isTrue();

        TimeBlock persisted = management.find(
                fixture.tenantId(),
                block.id()
        );

        assertThat(persisted.start())
                .isEqualTo(newStart);

        assertThat(persisted.end())
                .isEqualTo(newEnd);

        assertThat(persisted.reason())
                .isEqualTo("Período atualizado");

        assertThat(persisted.cancelledBy())
                .isEqualTo(actor);

        assertThat(countBlockRows(
                fixture.tenantId(),
                block.id()
        )).isEqualTo(1L);
    }

    private TimeBlock createBlock(
            Fixture fixture,
            UUID professionalId
    ) {

        return availability.addBlock(
                fixture.tenantId(),
                professionalId,
                fixture.start(),
                fixture.start().plusSeconds(3600),
                "Bloqueio de homologação"
        );
    }

    private OccupancyDashboardQueryPort.Query occupancyQuery(
            Fixture fixture
    ) {

        return new OccupancyDashboardQueryPort.Query(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start().minusSeconds(3600),
                fixture.start().plusSeconds(14400),
                Instant.now()
        );
    }

    private long countBlockRows(
            UUID tenantId,
            UUID blockId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT count(*)
                        FROM availability_blocks
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Long.class,
                tenantId,
                blockId
        );

        return count == null ? 0L : count;
    }

    private UUID createOwner(UUID tenantId) {

        UUID userId = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE', now())
                        """,
                userId,
                userId + "@example.test",
                "synthetic-test-password-hash",
                "Usuário de homologação"
        );

        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, 'TENANT_OWNER', 'ACTIVE')
                        """,
                tenantId,
                userId
        );

        return userId;
    }
}
