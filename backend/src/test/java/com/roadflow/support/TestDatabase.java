package com.roadflow.support;

import com.roadflow.db.JdbcDb;
import com.roadflow.db.Transactions;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * A throwaway database with the real schema, on the PostgreSQL started by docker compose.
 * Each thread gets its own connection, so concurrency tests behave like real requests.
 */
public final class TestDatabase implements JdbcDb.Connections, Transactions, AutoCloseable {

    private static final String ADMIN_URL =
            env("DB_URL", "jdbc:postgresql://localhost:5432/roadflow");
    private static final String USER = env("DB_USER", "roadflow");
    private static final String PASSWORD = env("DB_PASSWORD", "roadflow");

    private final String name = "rf_test_" + UUID.randomUUID().toString().replace("-", "");
    private final String url =
            ADMIN_URL.substring(0, ADMIN_URL.lastIndexOf('/') + 1) + name;
    private final ThreadLocal<Connection> current = new ThreadLocal<>();

    public TestDatabase() {
        try {
            admin("CREATE DATABASE " + name);
            try (Connection c = open(); Statement s = c.createStatement()) {
                s.execute(script("/db/migration/V1__schema.sql"));
                s.execute(script("/db/migration/V2__reference_data.sql"));
                s.execute(script("/db/migration/V3__minimum_length.sql"));
                s.execute(script("/db/migration/V4__curing_time.sql"));
                s.execute(script("/db/migration/V5__revocation.sql"));
                s.execute(script("/db/migration/V6__realignment.sql"));
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException(
                    "Cannot prepare the test database. Is 'docker compose up -d' running?", e);
        }
    }

    @Override
    public Connection acquire() throws SQLException {
        Connection c = current.get();
        return c != null ? c : open();
    }

    @Override
    public void release(Connection connection) throws SQLException {
        if (connection != current.get()) {
            connection.close();
        }
    }

    @Override
    public <T> T run(Supplier<T> work) {
        if (current.get() != null) {
            return work.get();
        }
        try (Connection c = open()) {
            c.setAutoCommit(false);
            current.set(c);
            try {
                T result = work.get();
                c.commit();
                return result;
            } catch (RuntimeException | Error e) {
                c.rollback();
                throw e;
            } finally {
                current.remove();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() throws SQLException {
        admin("DROP DATABASE " + name + " WITH (FORCE)");
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(url, USER, PASSWORD);
    }

    private static void admin(String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection(ADMIN_URL, USER, PASSWORD);
                Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static String script(String path) throws IOException {
        try (InputStream in = TestDatabase.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("Missing " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
