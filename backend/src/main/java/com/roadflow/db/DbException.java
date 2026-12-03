package com.roadflow.db;

import java.sql.SQLException;

public class DbException extends RuntimeException {
    private final String sqlState;

    public DbException(SQLException cause) {
        super(cause.getMessage(), cause);
        this.sqlState = cause.getSQLState();
    }

    public String sqlState() {
        return sqlState;
    }
}
