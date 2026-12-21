import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

public final class NeonConnectivityCheck {

    private static final String DATABASE = "spaflow_db";
    private static final String APP = "spaflow_app";
    private static final String MIGRATOR = "spaflow_migrator";

    private static final Map<String, String> REQUIRED_OPTIONS = Map.of(
            "sslmode", "verify-full",
            "sslfactory", "org.postgresql.ssl.DefaultJavaSSLFactory"
    );

    private static final String CHECK_SQL = """
            SELECT current_database() AS db_name,
                   current_user AS role_name,
                   session_user AS session_name,
                   current_setting('server_version_num')::integer AS version_num,
                   current_setting('transaction_read_only') = 'on' AS read_only,
                   pg_get_userbyid(d.datdba) = 'spaflow_migrator' AS owner_ok,
                   pg_has_role(current_user, 'neon_superuser', 'MEMBER') AS neon_admin,
                   r.rolcanlogin AS can_login,
                   r.rolsuper AS is_superuser,
                   r.rolcreatedb AS can_create_db,
                   r.rolcreaterole AS can_create_role,
                   r.rolreplication AS can_replicate,
                   r.rolbypassrls AS can_bypass_rls,
                   has_database_privilege(current_user, current_database(), 'CREATE') AS db_create,
                   has_schema_privilege(current_user, 'public', 'CREATE') AS schema_create,
                   has_schema_privilege(current_user, 'public', 'USAGE') AS schema_usage,
                   to_regclass('public.flyway_schema_history') IS NOT NULL AS flyway_history
            FROM pg_catalog.pg_database d
            JOIN pg_catalog.pg_roles r ON r.rolname = current_user
            WHERE d.datname = current_database()
            """;

    private NeonConnectivityCheck() {
    }

    public static void main(String[] args) {
        try {
            String appUrl = required("DB_URL");
            String migrationUrl = required("DB_MIGRATION_URL");
            String appUser = required("DB_USERNAME");
            String migrationUser = required("DB_MIGRATION_USERNAME");
            String appPassword = required("DB_PASSWORD");
            String migrationPassword = required("DB_MIGRATION_PASSWORD");

            require(APP.equals(appUser), "DB_USERNAME inesperado.");
            require(MIGRATOR.equals(migrationUser), "DB_MIGRATION_USERNAME inesperado.");
            require(!appPassword.equals(migrationPassword), "As senhas devem ser diferentes.");

            URI appUri = validateUrl(appUrl, "DB_URL");
            URI migrationUri = validateUrl(migrationUrl, "DB_MIGRATION_URL");
            require(appUri.getHost().equalsIgnoreCase(migrationUri.getHost()),
                    "As duas conexoes devem apontar ao mesmo endpoint direto.");

            DriverManager.setLoginTimeout(20);
            int migrationVersion = check(
                    migrationUrl, migrationUser, migrationPassword, true
            );
            int appVersion = check(appUrl, appUser, appPassword, false);
            require(appVersion == migrationVersion, "Versoes PostgreSQL divergentes.");

            System.out.println("Neon: duas conexoes JDBC TLS verificadas, somente leitura.");
            System.out.println("PostgreSQL major: " + appVersion / 10000);
            if (appVersion / 10000 != 17) {
                System.out.println("ATENCAO: versao diferente da baseline 17; compatibilidade pendente.");
            }
            System.out.println("Nenhuma migration ou escrita de negocio executada.");
        } catch (CheckFailure exception) {
            System.err.println(exception.getMessage());
            System.exit(1);
        } catch (SQLException exception) {
            String state = exception.getSQLState();
            System.err.println("Falha JDBC. SQLState: "
                    + (state != null && state.matches("[0-9A-Z]{5}") ? state : "indisponivel"));
            System.exit(1);
        } catch (Exception exception) {
            // Nao imprimir excecoes brutas: podem conter URLs ou credenciais.
            System.err.println("Falha inesperada na verificacao JDBC.");
            System.exit(1);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        require(value != null && !value.isBlank(), "Secret ausente: " + name);
        return value;
    }

    private static URI validateUrl(String value, String name) {
        require(value.startsWith("jdbc:postgresql://"), name + ": formato JDBC invalido.");
        URI uri;
        try {
            uri = URI.create(value.substring(5));
        } catch (IllegalArgumentException exception) {
            throw new CheckFailure(name + ": URL malformada.");
        }
        String host = uri.getHost();
        require(host != null
                        && host.toLowerCase(Locale.ROOT).endsWith(".neon.tech")
                        && !host.toLowerCase(Locale.ROOT).contains("-pooler"),
                name + ": use o hostname direto do Neon.");
        require(uri.getPort() == -1 || uri.getPort() == 5432, name + ": porta invalida.");
        require(("/" + DATABASE).equals(uri.getRawPath()), name + ": banco incorreto.");
        require(uri.getRawUserInfo() == null && uri.getRawFragment() == null,
                name + ": URL nao deve conter credenciais ou fragmento.");

        Map<String, String> options = new HashMap<>();
        require(uri.getRawQuery() != null, name + ": opcoes TLS ausentes.");
        for (String part : uri.getRawQuery().split("&", -1)) {
            String[] pair = part.split("=", 2);
            require(pair.length == 2 && options.putIfAbsent(pair[0], pair[1]) == null,
                    name + ": opcoes JDBC invalidas.");
        }
        require(REQUIRED_OPTIONS.equals(options),
                name + ": use sslmode=verify-full e DefaultJavaSSLFactory, sem outros parametros.");
        return uri;
    }

    private static int check(
            String url, String user, String password, boolean migration
    ) throws SQLException {
        String label = migration ? "MIGRATOR" : "APP";
        Properties properties = new Properties();
        properties.setProperty("user", user);
        properties.setProperty("password", password);
        properties.setProperty("connectTimeout", "20");
        properties.setProperty("socketTimeout", "30");
        properties.setProperty("readOnlyMode", "transaction");

        System.out.println(label + ": iniciando verificacao somente leitura.");
        try (Connection connection = DriverManager.getConnection(url, properties)) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(30);
                try (ResultSet rows = statement.executeQuery(CHECK_SQL)) {
                    require(rows.next(), label + ": metadados indisponiveis.");
                    require(DATABASE.equals(rows.getString("db_name"))
                                    && user.equals(rows.getString("role_name"))
                                    && user.equals(rows.getString("session_name")),
                            label + ": identidade ou banco incorreto.");
                    require(rows.getBoolean("read_only"), label + ": transacao nao esta somente leitura.");
                    require(rows.getBoolean("owner_ok"), label + ": proprietario do banco incorreto.");
                    require(rows.getBoolean("can_login") && !rows.getBoolean("is_superuser"),
                            label + ": atributos LOGIN/SUPERUSER inesperados.");
                    if (migration) {
                        require(rows.getBoolean("db_create") && rows.getBoolean("schema_create"),
                                label + ": faltam permissoes estruturais no banco/schema public.");
                    } else {
                        require(!rows.getBoolean("neon_admin")
                                        && !rows.getBoolean("can_create_db")
                                        && !rows.getBoolean("can_create_role")
                                        && !rows.getBoolean("can_replicate")
                                        && !rows.getBoolean("can_bypass_rls")
                                        && !rows.getBoolean("db_create")
                                        && !rows.getBoolean("schema_create"),
                                label + ": privilegios excessivos.");
                    }
                    int version = rows.getInt("version_num");
                    System.out.println(label + ": identidade e privilegios basicos OK.");
                    System.out.println(label + ": schema public USAGE = " + rows.getBoolean("schema_usage"));
                    System.out.println(label + ": historico Flyway presente = " + rows.getBoolean("flyway_history"));
                    require(!rows.next(), label + ": metadados duplicados.");
                    return version;
                }
            } finally {
                connection.rollback();
            }
        } finally {
            properties.clear();
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new CheckFailure(message);
        }
    }

    private static final class CheckFailure extends RuntimeException {
        private CheckFailure(String message) {
            super(message);
        }
    }
}
