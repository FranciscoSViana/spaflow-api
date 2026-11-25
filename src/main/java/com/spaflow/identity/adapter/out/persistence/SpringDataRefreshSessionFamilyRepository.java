package com.spaflow.identity.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SpringDataRefreshSessionFamilyRepository
        extends JpaRepository<RefreshSessionFamilyJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT family
            FROM RefreshSessionFamilyJpaEntity family
            WHERE family.id = :id
            """)
    Optional<RefreshSessionFamilyJpaEntity> findByIdForUpdate(
            @Param("id") UUID id
    );
}
