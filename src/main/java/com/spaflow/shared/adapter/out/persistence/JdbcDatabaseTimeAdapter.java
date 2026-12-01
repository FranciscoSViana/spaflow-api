package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;

@Repository
public class JdbcDatabaseTimeAdapter  implements DatabaseTimePort {

    private static final String CURRENT_DATABASE_TIME_SQL =
            """
                    SELECT clock_timestamp()
                    """;

    private final JdbcTemplate jdbc;

    public JdbcDatabaseTimeAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(
                jdbc,
                "JdbcTemplate obrigatório."
        );
    }

    @Override
    public Instant now() {

        OffsetDateTime databaseTime =
                jdbc.queryForObject(
                        CURRENT_DATABASE_TIME_SQL,
                        OffsetDateTime.class
                );

        if (databaseTime == null) {

            throw new IllegalStateException(
                    "Não foi possível obter a referência "
                            + "temporal do banco de dados."
            );
        }

        return databaseTime.toInstant();
    }
}
