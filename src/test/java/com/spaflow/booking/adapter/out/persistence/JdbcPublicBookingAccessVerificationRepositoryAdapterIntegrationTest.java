package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.PublicBookingAccessVerificationRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort.VerifiedContact;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcPublicBookingAccessVerificationRepositoryAdapterIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private PublicBookingAccessVerificationRepositoryPort repository;

    @Autowired
    private PublicBookingVerifiedContactRepositoryPort contacts;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private CustomerVerificationRepositoryPort creationRepository;

    private TransactionTemplate tx;

    private PublicBookingFixture booking;

    private VerifiedContact contact;

    private UUID verificationId;

    private Instant now;

    private static final String HASH = "a".repeat(64);

    private static final String NEW_HASH = "b".repeat(64);

    @BeforeEach
    void setUp() throws Exception {

        tx = new TransactionTemplate(transactionManager);

        booking = createPublicBooking();

        contact = contacts.find(
                booking.tenantId(),
                booking.bookingId()
        ).orElseThrow();

        verificationId = UUID.randomUUID();

        now = Instant.now().truncatedTo(
                ChronoUnit.SECONDS
        );

        tx.executeWithoutResult(status ->
                repository.create(
                        verificationId,
                        contact,
                        HASH,
                        now,
                        now.plusSeconds(300)
                )
        );
    }

    @Test
    void shouldPersistManagementVerification() {

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(result.id())
                .isEqualTo(verificationId);

        assertThat(result.bookingId())
                .isEqualTo(booking.bookingId());

        assertThat(result.codeHash())
                .isEqualTo(HASH);

        assertThat(result.attempts()).isZero();

        assertThat(result.resendCount()).isZero();

        assertThat(result.consumedAt()).isNull();

        String purpose = jdbc.queryForObject("""
                        SELECT purpose
                        FROM public_customer_verifications
                        WHERE id = ?
                        """,
                String.class,
                verificationId
        );

        assertThat(purpose)
                .isEqualTo("BOOKING_MANAGEMENT");
    }

    @Test
    void shouldNotFindVerificationFromAnotherTenant() {

        var result = tx.execute(status ->
                repository.find(
                        UUID.randomUUID(),
                        booking.bookingId(),
                        verificationId
                )
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldNotFindVerificationFromAnotherBooking() {

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        UUID.randomUUID(),
                        verificationId
                )
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldNotFindOriginalCreationVerification() {

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        booking.verificationId()
                )
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldFindVerificationForUpdate() {

        var result = tx.execute(status ->
                repository.findForUpdate(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                )
        );

        assertThat(result).isPresent();
    }

    @Test
    void shouldNotLockCreationVerification() {

        var result = tx.execute(status ->
                repository.findForUpdate(
                        booking.tenantId(),
                        booking.bookingId(),
                        booking.verificationId()
                )
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldRegisterFailedAttemptsUpToMaximum() {

        tx.executeWithoutResult(status -> {

            for (int i = 0; i < 5; i++) {

                assertThat(
                        repository.registerFailedAttempt(
                                booking.tenantId(),
                                booking.bookingId(),
                                verificationId,
                                now
                        )
                ).isTrue();
            }

            assertThat(
                    repository.registerFailedAttempt(
                            booking.tenantId(),
                            booking.bookingId(),
                            verificationId,
                            now
                    )
            ).isFalse();
        });

        assertThat(readAttempts()).isEqualTo(5);
    }

    @Test
    void shouldRejectAttemptForExpiredVerification() {

        boolean updated = Boolean.TRUE.equals(
                tx.execute(status ->
                        repository.registerFailedAttempt(
                                booking.tenantId(),
                                booking.bookingId(),
                                verificationId,
                                now.plusSeconds(300)
                        )
                )
        );

        assertThat(updated).isFalse();

        assertThat(readAttempts()).isZero();
    }

    @Test
    void shouldConsumeVerificationOnlyOnce() {

        tx.executeWithoutResult(status -> {

            assertThat(
                    repository.markVerifiedAndConsumed(
                            booking.tenantId(),
                            booking.bookingId(),
                            verificationId,
                            now.plusSeconds(1)
                    )
            ).isTrue();

            assertThat(
                    repository.markVerifiedAndConsumed(
                            booking.tenantId(),
                            booking.bookingId(),
                            verificationId,
                            now.plusSeconds(2)
                    )
            ).isFalse();
        });

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(result.verifiedAt())
                .isEqualTo(now.plusSeconds(1));

        assertThat(result.consumedAt())
                .isEqualTo(now.plusSeconds(1));

        Integer count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_customer_verifications
                        WHERE id = ?
                          AND verification_token_hash IS NULL
                          AND token_expires_at IS NULL
                        """,
                Integer.class,
                verificationId
        );

        assertThat(count).isEqualTo(1);
    }

    @Test
    void shouldRejectConsumptionAtExpiration() {

        var result = tx.execute(status ->
                repository.markVerifiedAndConsumed(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId,
                        now.plusSeconds(300)
                )
        );

        assertThat(result).isFalse();
    }

    @Test
    void shouldRejectConsumptionFromAnotherBooking() {

        var result = tx.execute(status ->
                repository.markVerifiedAndConsumed(
                        booking.tenantId(),
                        UUID.randomUUID(),
                        verificationId,
                        now
                )
        );

        assertThat(result).isFalse();
    }

    @Test
    void shouldReplaceCodeAndResetAttempts() {

        tx.executeWithoutResult(status -> {

            repository.registerFailedAttempt(
                    booking.tenantId(),
                    booking.bookingId(),
                    verificationId,
                    now
            );

            assertThat(repository.replaceCode(
                    booking.tenantId(),
                    booking.bookingId(),
                    verificationId,
                    NEW_HASH,
                    now.plusSeconds(360),
                    now.plusSeconds(60),
                    now
            )).isTrue();
        });

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(result.codeHash())
                .isEqualTo(NEW_HASH);

        assertThat(result.attempts()).isZero();

        assertThat(result.resendCount()).isEqualTo(1);

        assertThat(result.expiresAt())
                .isEqualTo(now.plusSeconds(360));
    }

    @Test
    void shouldRejectResendBeforeCooldown() {

        var result = tx.execute(status ->
                repository.replaceCode(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId,
                        NEW_HASH,
                        now.plusSeconds(359),
                        now.plusSeconds(59),
                        now.minusSeconds(1)
                )
        );

        assertThat(result).isFalse();
    }

    @Test
    void shouldRejectReplacementWithSameCodeHash() {

        var result = tx.execute(status ->
                repository.replaceCode(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId,
                        HASH,
                        now.plusSeconds(360),
                        now.plusSeconds(60),
                        now
                )
        );

        assertThat(result).isFalse();
    }

    @Test
    void shouldRejectResendAfterConsumption() {

        tx.executeWithoutResult(status -> {

            repository.markVerifiedAndConsumed(
                    booking.tenantId(),
                    booking.bookingId(),
                    verificationId,
                    now
            );

            assertThat(repository.replaceCode(
                    booking.tenantId(),
                    booking.bookingId(),
                    verificationId,
                    NEW_HASH,
                    now.plusSeconds(360),
                    now.plusSeconds(60),
                    now
            )).isFalse();
        });
    }

    @Test
    void shouldRollbackVerificationConsumption() {

        tx.executeWithoutResult(status -> {

            assertThat(
                    repository.markVerifiedAndConsumed(
                            booking.tenantId(),
                            booking.bookingId(),
                            verificationId,
                            now
                    )
            ).isTrue();

            status.setRollbackOnly();
        });

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(result.consumedAt()).isNull();

        assertThat(result.verifiedAt()).isNull();
    }

    @Test
    void shouldRequireExistingTransaction() {

        assertThatThrownBy(() ->
                repository.findForUpdate(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }


    @Test
    void shouldNotFindManagementVerificationUsingCreationRepository() {

        var result = tx.execute(status ->
                creationRepository.find(
                        booking.tenantId(),
                        verificationId
                )
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldNotLockManagementVerificationUsingCreationRepository() {

        var result = tx.execute(status ->
                creationRepository.findForUpdate(
                        booking.tenantId(),
                        verificationId
                )
        );

        assertThat(result).isEmpty();
    }

    @Test
    void shouldNotIncrementManagementAttemptsUsingCreationRepository() {

        var result = tx.execute(status ->
                creationRepository.registerFailedAttempt(
                        booking.tenantId(),
                        verificationId,
                        5
                )
        );

        assertThat(result).isFalse();

        assertThat(readAttempts()).isZero();
    }

    @Test
    void shouldNotMarkManagementVerificationUsingCreationRepository() {

        var result = tx.execute(status ->
                creationRepository.markVerified(
                        booking.tenantId(),
                        verificationId,
                        contact.channel(),
                        now,
                        "c".repeat(64),
                        now.plusSeconds(600)
                )
        );

        assertThat(result).isFalse();
    }

    @Test
    void shouldNotReplaceManagementCodeUsingCreationRepository() {

        var result = tx.execute(status ->
                creationRepository.replaceCode(
                        booking.tenantId(),
                        verificationId,
                        contact.channel(),
                        NEW_HASH,
                        now.plusSeconds(360),
                        now.plusSeconds(60),
                        3,
                        now
                )
        );

        assertThat(result).isFalse();

        var verification = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(verification.codeHash())
                .isEqualTo(HASH);

        assertThat(verification.resendCount())
                .isZero();
    }

    @Test
    void shouldRejectConsumptionAfterMaximumFailedAttempts() {

        tx.executeWithoutResult(status -> {

            for (int i = 0; i < 5; i++) {

                assertThat(repository.registerFailedAttempt(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId,
                        now
                )).isTrue();
            }

            assertThat(repository.markVerifiedAndConsumed(
                    booking.tenantId(),
                    booking.bookingId(),
                    verificationId,
                    now
            )).isFalse();
        });

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(result.attempts()).isEqualTo(5);
        assertThat(result.verifiedAt()).isNull();
        assertThat(result.consumedAt()).isNull();
    }

    @Test
    void shouldRejectResendAfterMaximumResends() {

        tx.executeWithoutResult(status -> {

            for (int i = 1; i <= 3; i++) {

                Instant resendAt = now.plusSeconds(i * 60L);

                String replacementHash =
                        String.valueOf(i).repeat(64);

                assertThat(repository.replaceCode(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId,
                        replacementHash,
                        resendAt.plusSeconds(300),
                        resendAt,
                        resendAt.minusSeconds(60)
                )).isTrue();
            }

            Instant fourthResendAt = now.plusSeconds(240);

            assertThat(repository.replaceCode(
                    booking.tenantId(),
                    booking.bookingId(),
                    verificationId,
                    NEW_HASH,
                    fourthResendAt.plusSeconds(300),
                    fourthResendAt,
                    fourthResendAt.minusSeconds(60)
            )).isFalse();
        });

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(result.resendCount()).isEqualTo(3);

        assertThat(result.codeHash())
                .isEqualTo("3".repeat(64));
    }

    @Test
    void shouldNotConsumeOriginalCreationVerification() {

        var result = tx.execute(status ->
                repository.markVerifiedAndConsumed(
                        booking.tenantId(),
                        booking.bookingId(),
                        booking.verificationId(),
                        now
                )
        );

        assertThat(result).isFalse();
    }

    @Test
    void shouldNotModifyVerificationFromAnotherTenant() {

        UUID anotherTenantId = UUID.randomUUID();

        tx.executeWithoutResult(status -> {

            assertThat(repository.registerFailedAttempt(
                    anotherTenantId,
                    booking.bookingId(),
                    verificationId,
                    now
            )).isFalse();

            assertThat(repository.markVerifiedAndConsumed(
                    anotherTenantId,
                    booking.bookingId(),
                    verificationId,
                    now
            )).isFalse();

            assertThat(repository.replaceCode(
                    anotherTenantId,
                    booking.bookingId(),
                    verificationId,
                    NEW_HASH,
                    now.plusSeconds(360),
                    now.plusSeconds(60),
                    now
            )).isFalse();
        });

        var result = tx.execute(status ->
                repository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(result.attempts()).isZero();
        assertThat(result.resendCount()).isZero();
        assertThat(result.consumedAt()).isNull();
        assertThat(result.verifiedAt()).isNull();
        assertThat(result.codeHash()).isEqualTo(HASH);
    }

    private int readAttempts() {

        return jdbc.queryForObject("""
                        SELECT attempts
                        FROM public_customer_verifications
                        WHERE id = ?
                        """,
                Integer.class,
                verificationId
        );
    }
}
