
package com.spaflow.identity.support;

import com.spaflow.identity.adapter.out.security.Argon2PasswordHasherAdapter;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalAuthenticationFixtureGeneratorTest {

    private static final String SPA_DA_LU =
            "4bd0b28a-90ca-477c-ab4f-db72653fc79a";

    private static final String SPA_HOMOLOGACAO =
            "2088ca87-97d5-4c98-8e09-d12d77133b7a";

    private final Argon2PasswordHasherAdapter passwordHasher =
            new Argon2PasswordHasherAdapter();

    @Test
    void generateLocalAuthenticationFixtures() throws Exception {

        String password = requiredEnvironment(
                "SPAFLOW_FIXTURE_PASSWORD"
        );

        String output = requiredEnvironment(
                "SPAFLOW_FIXTURE_SQL_OUTPUT"
        );

        validatePassword(password);

        List<Fixture> fixtures = List.of(

                new Fixture(
                        UUID.randomUUID(),
                        "Administrador Global Homologacao",
                        "platform.admin@example.test",
                        Context.PLATFORM,
                        List.of()
                ),

                new Fixture(
                        UUID.randomUUID(),
                        "Administrador Spa da Lu",
                        "spa.admin@example.test",
                        Context.TENANT,
                        List.of(SPA_DA_LU)
                ),

                new Fixture(
                        UUID.randomUUID(),
                        "Administrador Spa Homologacao",
                        "spa2.admin@example.test",
                        Context.TENANT,
                        List.of(SPA_HOMOLOGACAO)
                ),

                new Fixture(
                        UUID.randomUUID(),
                        "Administrador Multi Tenant",
                        "multi.admin@example.test",
                        Context.TENANT,
                        List.of(
                                SPA_DA_LU,
                                SPA_HOMOLOGACAO
                        )
                ),

                new Fixture(
                        UUID.randomUUID(),
                        "Cliente Homologacao",
                        "cliente.spa@example.test",
                        Context.CUSTOMER,
                        List.of()
                )
        );

        StringBuilder sql = new StringBuilder();

        sql.append("""
                -- SpaFlow - Massa de homologacao local
                -- Nao executar em producao.
                -- Nao adicionar este arquivo ao Git.
                
                BEGIN;
                
                SET LOCAL lock_timeout = '5s';
                SET LOCAL statement_timeout = '30s';
                
                DO $fixture$
                BEGIN
                
                    IF current_database() <> 'spaflow_db' THEN
                        RAISE EXCEPTION
                            'Banco de dados nao autorizado';
                    END IF;
                
                    IF current_user <> 'spaflow_app' THEN
                        RAISE EXCEPTION
                            'Usuario de banco nao autorizado';
                    END IF;
                
                    IF inet_server_addr() IS NULL
                       OR NOT (
                           inet_server_addr() <<= inet '127.0.0.0/8'
                           OR inet_server_addr() = inet '::1'
                       ) THEN
                
                        RAISE EXCEPTION
                            'Conexao nao identificada como local';
                
                    END IF;
                
                    IF NOT EXISTS (
                        SELECT 1
                        FROM public.flyway_schema_history
                        WHERE version = '070'
                          AND success = TRUE
                    ) THEN
                
                        RAISE EXCEPTION
                            'Migration V070 nao encontrada';
                
                    END IF;
                
                END;
                $fixture$;
                
                LOCK TABLE public.users
                    IN SHARE ROW EXCLUSIVE MODE;
                
                LOCK TABLE public.tenant_memberships
                    IN SHARE ROW EXCLUSIVE MODE;
                
                LOCK TABLE public.platform_access_memberships
                    IN SHARE ROW EXCLUSIVE MODE;
                
                LOCK TABLE public.customer_accounts
                    IN SHARE ROW EXCLUSIVE MODE;
                
                """);

        appendPreconditions(sql, fixtures);

        for (Fixture fixture : fixtures) {

            String passwordHash =
                    passwordHasher.hash(password);

            assertTrue(
                    passwordHasher.matches(
                            password,
                            passwordHash
                    ),
                    "Hash Argon2 invalido"
            );

            appendUser(
                    sql,
                    fixture,
                    passwordHash
            );

            switch (fixture.context()) {

                case PLATFORM -> appendPlatformMembership(
                        sql,
                        fixture
                );

                case TENANT -> appendTenantMemberships(
                        sql,
                        fixture
                );

                case CUSTOMER -> appendCustomerAccount(
                        sql,
                        fixture
                );
            }
        }

        appendValidation(sql, fixtures);

        sql.append("\nCOMMIT;\n");

        appendReport(sql, fixtures);

        Path outputPath = Path.of(output)
                .toAbsolutePath()
                .normalize();

        Files.createDirectories(
                outputPath.getParent()
        );

        Files.writeString(
                outputPath,
                sql.toString(),
                StandardCharsets.UTF_8
        );
    }

    private void appendPreconditions(
            StringBuilder sql,
            List<Fixture> fixtures
    ) {

        sql.append("""
                DO $fixture$
                BEGIN
                
                    IF (
                        SELECT COUNT(*)
                        FROM public.tenants
                        WHERE status = 'ACTIVE'
                          AND (
                              (id = '%s' AND slug = 'spa-da-lu')
                              OR
                              (id = '%s' AND slug = 'spa-homologacao')
                          )
                    ) <> 2 THEN
                
                        RAISE EXCEPTION
                            'Tenants de homologacao invalidos';
                
                    END IF;
                
                    IF (
                        SELECT COUNT(*)
                        FROM public.access_roles
                        WHERE tenant_id IS NULL
                          AND code = 'PLATFORM_OWNER'
                    ) <> 1 THEN
                
                        RAISE EXCEPTION
                            'Papel PLATFORM_OWNER invalido';
                
                    END IF;
                
                    IF EXISTS (
                        SELECT 1
                        FROM public.users
                        WHERE lower(email) IN (%s)
                    ) THEN
                
                        RAISE EXCEPTION
                            'Massa ja existente. Nenhum usuario alterado';
                
                    END IF;
                
                END;
                $fixture$;
                
                """.formatted(
                SPA_DA_LU,
                SPA_HOMOLOGACAO,
                emails(fixtures)
        ));
    }

    private void appendUser(
            StringBuilder sql,
            Fixture fixture,
            String passwordHash
    ) {

        sql.append("""
                INSERT INTO public.users (
                    id,
                    email,
                    password_hash,
                    full_name,
                    status,
                    email_verified_at,
                    created_at,
                    updated_at
                )
                VALUES (
                    %s,
                    %s,
                    %s,
                    %s,
                    'ACTIVE',
                    now(),
                    now(),
                    now()
                );
                
                """.formatted(
                literal(fixture.id().toString()),
                literal(fixture.email()),
                literal(passwordHash),
                literal(fixture.fullName())
        ));
    }

    private void appendPlatformMembership(
            StringBuilder sql,
            Fixture fixture
    ) {

        sql.append("""
                INSERT INTO public.platform_access_memberships (
                    user_id,
                    role_id,
                    status
                )
                SELECT
                    %s,
                    r.id,
                    'ACTIVE'
                FROM public.access_roles r
                WHERE r.tenant_id IS NULL
                  AND r.code = 'PLATFORM_OWNER';
                
                """.formatted(
                literal(fixture.id().toString())
        ));
    }

    private void appendTenantMemberships(
            StringBuilder sql,
            Fixture fixture
    ) {

        for (String tenantId : fixture.tenantIds()) {

            sql.append("""
                    INSERT INTO public.tenant_memberships (
                        tenant_id,
                        user_id,
                        role,
                        status
                    )
                    VALUES (
                        %s,
                        %s,
                        'TENANT_OWNER',
                        'ACTIVE'
                    );
                    
                    """.formatted(
                    literal(tenantId),
                    literal(fixture.id().toString())
            ));
        }
    }

    private void appendCustomerAccount(
            StringBuilder sql,
            Fixture fixture
    ) {

        sql.append("""
                INSERT INTO public.customer_accounts (
                    user_id,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (
                    %s,
                    'ACTIVE',
                    now(),
                    now()
                );
                
                """.formatted(
                literal(fixture.id().toString())
        ));
    }

    private void appendValidation(
            StringBuilder sql,
            List<Fixture> fixtures
    ) {

        String userIds = String.join(
                ", ",
                fixtures.stream()
                        .map(Fixture::id)
                        .map(UUID::toString)
                        .map(id -> literal(id) + "::uuid")
                        .toList()
        );

        sql.append("""
                DO $fixture$
                BEGIN
                
                    IF (
                        SELECT COUNT(*)
                        FROM public.users
                        WHERE id IN (%1$s)
                          AND status = 'ACTIVE'
                          AND email_verified_at IS NOT NULL
                    ) <> 5 THEN
                
                        RAISE EXCEPTION
                            'Quantidade de usuarios invalida';
                
                    END IF;
                
                    IF (
                        SELECT COUNT(*)
                        FROM public.platform_access_memberships
                        WHERE user_id IN (%1$s)
                          AND status = 'ACTIVE'
                    ) <> 1 THEN
                
                        RAISE EXCEPTION
                            'Quantidade de membros globais invalida';
                
                    END IF;
                
                    IF (
                        SELECT COUNT(*)
                        FROM public.tenant_memberships
                        WHERE user_id IN (%1$s)
                          AND status = 'ACTIVE'
                          AND role = 'TENANT_OWNER'
                    ) <> 4 THEN
                
                        RAISE EXCEPTION
                            'Quantidade de membros tenant invalida';
                
                    END IF;
                
                    IF (
                        SELECT COUNT(*)
                        FROM public.customer_accounts
                        WHERE user_id IN (%1$s)
                          AND status = 'ACTIVE'
                    ) <> 1 THEN
                
                        RAISE EXCEPTION
                            'Quantidade de clientes invalida';
                
                    END IF;
                
                    IF EXISTS (
                        SELECT 1
                        FROM public.customer_accounts c
                        WHERE c.user_id IN (%1$s)
                          AND (
                              EXISTS (
                                  SELECT 1
                                  FROM public.tenant_memberships m
                                  WHERE m.user_id = c.user_id
                              )
                              OR EXISTS (
                                  SELECT 1
                                  FROM public.platform_access_memberships p
                                  WHERE p.user_id = c.user_id
                              )
                          )
                    ) THEN
                
                        RAISE EXCEPTION
                            'Cliente possui vinculo administrativo';
                
                    END IF;
                
                END;
                $fixture$;
                
                """.formatted(userIds));
    }

    private void appendReport(
            StringBuilder sql,
            List<Fixture> fixtures
    ) {

        sql.append("""
                SELECT
                    u.full_name,
                    u.email,
                    'PLATFORM' AS context,
                    r.code AS role,
                    'GLOBAL' AS tenant,
                    u.status
                FROM public.users u
                JOIN public.platform_access_memberships p
                    ON p.user_id = u.id
                JOIN public.access_roles r
                    ON r.id = p.role_id
                WHERE lower(u.email) IN (%1$s)
                
                UNION ALL
                
                SELECT
                    u.full_name,
                    u.email,
                    'TENANT',
                    m.role,
                    t.slug,
                    u.status
                FROM public.users u
                JOIN public.tenant_memberships m
                    ON m.user_id = u.id
                JOIN public.tenants t
                    ON t.id = m.tenant_id
                WHERE lower(u.email) IN (%1$s)
                
                UNION ALL
                
                SELECT
                    u.full_name,
                    u.email,
                    'CUSTOMER',
                    'CUSTOMER',
                    'GLOBAL',
                    u.status
                FROM public.users u
                JOIN public.customer_accounts c
                    ON c.user_id = u.id
                WHERE lower(u.email) IN (%1$s)
                
                ORDER BY context, email, tenant;
                
                """.formatted(emails(fixtures)));
    }

    private String emails(List<Fixture> fixtures) {

        return String.join(
                ", ",
                fixtures.stream()
                        .map(Fixture::email)
                        .map(this::literal)
                        .toList()
        );
    }

    private String literal(String value) {

        return "'" + value.replace("'", "''") + "'";
    }

    private String requiredEnvironment(String name) {

        String value = System.getenv(name);

        if (value == null || value.isBlank()) {

            throw new IllegalStateException(
                    "Variavel obrigatoria: " + name
            );
        }

        return value;
    }

    private void validatePassword(String password) {

        int characters = password.codePointCount(
                0,
                password.length()
        );

        int bytes = password.getBytes(
                StandardCharsets.UTF_8
        ).length;

        if (characters < 12 || bytes > 72) {

            throw new IllegalArgumentException(
                    "Senha deve possuir pelo menos 12 caracteres "
                            + "e no maximo 72 bytes UTF-8"
            );
        }
    }

    private enum Context {
        PLATFORM,
        TENANT,
        CUSTOMER
    }

    private record Fixture(
            UUID id,
            String fullName,
            String email,
            Context context,
            List<String> tenantIds
    ) {
    }
}
