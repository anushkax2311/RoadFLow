package com.roadflow.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** The small amount of database access the application needs. */
public interface Db {

    @FunctionalInterface
    interface RowMapper<T> {
        T map(ResultSet row) throws SQLException;
    }

    /** Runs a query, including INSERT ... RETURNING. */
    <T> List<T> query(String sql, RowMapper<T> mapper, Object... args);

    /** @return the number of rows changed */
    int update(String sql, Object... args);

    default <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... args) {
        return query(sql, mapper, args).stream().findFirst();
    }
}
