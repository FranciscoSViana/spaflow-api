package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.User;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class UserPersistenceAdapter implements UserRepositoryPort {

    private final SpringDataUserRepository repository;

    public UserPersistenceAdapter(
            SpringDataUserRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public User save(User user) {
        return repository.save(
                UserJpaEntity.fromDomain(user)
        ).toDomain();
    }

    @Override
    public Optional<User> findById(UUID id) {
        return repository.findById(id)
                .map(UserJpaEntity::toDomain);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return repository.findByEmail(normalizeEmail(email))
                .map(UserJpaEntity::toDomain);
    }

    @Override
    public boolean existsByEmail(String email) {
        return repository.existsByEmail(normalizeEmail(email));
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "E-mail obrigatório."
            );
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }
}
