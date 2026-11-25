package com.spaflow.identity.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataRefreshSessionRepository extends JpaRepository<RefreshSessionJpaEntity, UUID> {

    Optional<RefreshSessionJpaEntity> findByTokenHash(
            String tokenHash
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT session
            FROM RefreshSessionJpaEntity session
            WHERE session.tokenHash = :tokenHash
            """)
    Optional<RefreshSessionJpaEntity> findByTokenHashForUpdate(
            @Param("tokenHash") String tokenHash
    );


    @Modifying(
            flushAutomatically = true,
            clearAutomatically = true
    )
    @Query("""
            UPDATE RefreshSessionJpaEntity session
            SET session.revokedAt = :revokedAt
            WHERE session.familyId = :familyId
              AND session.revokedAt IS NULL
            """)
    int revokeActiveSessionsByFamilyId(
            @Param("familyId") UUID familyId,
            @Param("revokedAt") Instant revokedAt
    );

    @Query("""
            SELECT session.familyId
            FROM RefreshSessionJpaEntity session
            WHERE session.tokenHash = :tokenHash
            """)
    Optional<UUID> findFamilyIdByTokenHash(
            @Param("tokenHash") String tokenHash
    );
}
