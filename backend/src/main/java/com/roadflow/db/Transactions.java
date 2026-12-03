package com.roadflow.db;

import java.util.function.Supplier;

/** Runs work in one transaction: commit on return, roll back on any exception. */
public interface Transactions {
    <T> T run(Supplier<T> work);
}
