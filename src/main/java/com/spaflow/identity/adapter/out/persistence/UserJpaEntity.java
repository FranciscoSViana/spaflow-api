package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
public class UserJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false,
            columnDefinition = "text")
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private UserStatus status;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "created_at", nullable = false,
            updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserJpaEntity() {
    }

    public static UserJpaEntity fromDomain(User user) {
        UserJpaEntity entity = new UserJpaEntity();

        entity.id = user.id();
        entity.email = user.email();
        entity.passwordHash = user.passwordHash();
        entity.fullName = user.fullName();
        entity.status = user.status();
        entity.emailVerifiedAt = user.emailVerifiedAt();
        entity.createdAt = user.createdAt();
        entity.updatedAt = user.updatedAt();

        return entity;
    }

    public User toDomain() {
        return new User(
                id,
                email,
                passwordHash,
                fullName,
                status,
                emailVerifiedAt,
                createdAt,
                updatedAt
        );
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }
}
