package com.roadflow.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

public class JdbcDb implements Db {

    /** Where connections come from. Spring and the tests provide their own. */
    public interface Connections {
        Connection acquire() throws SQLException;

        void release(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    private interface Work<T> {
        T run(PreparedStatement statement) throws SQLException;
    }

    private final Connections connections;

    public JdbcDb(Connections connections) {
        this.connections = connections;
    }

    @Override
    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
        return execute(sql, args, statement -> {
            try (ResultSet rows = statement.executeQuery()) {
                List<T> out = new ArrayList<>();
                while (rows.next()) {
                    out.add(mapper.map(rows));
                }
                return out;
            }
        });
    }

    @Override
    public int update(String sql, Object... args) {
        return execute(sql, args, PreparedStatement::executeUpdate);
    }

    private <T> T execute(String sql, Object[] args, Work<T> work) {
        try {
            Connection connection = connections.acquire();
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (int i = 0; i < args.length; i++) {
                    Object arg = args[i] instanceof Instant instant
                            ? instant.atOffset(ZoneOffset.UTC)
                            : args[i];
                    statement.setObject(i + 1, arg);
                }
                return work.run(statement);
            } finally {
                connections.release(connection);
            }
        } catch (SQLException e) {
            throw new DbException(e);
        }
    }
}
