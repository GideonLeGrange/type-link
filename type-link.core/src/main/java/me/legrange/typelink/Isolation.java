package me.legrange.typelink;

import java.sql.Connection;

/**
 * The isolation level a {@link Database#transaction(Isolation, java.util.function.Function) transaction}
 * runs at.
 *
 * <p>{@link #DEFAULT} leaves whatever the connection already has, which is the database's (or the pool's)
 * choice. The other levels map one to one onto the {@code Connection.TRANSACTION_*} constants. READ UNCOMMITTED is
 * left out on purpose: PostgreSQL silently upgrades it, so offering it would promise something that is not portable.
 */
public enum Isolation {
    DEFAULT(-1),
    READ_COMMITTED(Connection.TRANSACTION_READ_COMMITTED),
    REPEATABLE_READ(Connection.TRANSACTION_REPEATABLE_READ),
    SERIALIZABLE(Connection.TRANSACTION_SERIALIZABLE);

    private final int jdbcLevel;

    Isolation(int jdbcLevel) {
        this.jdbcLevel = jdbcLevel;
    }

    int jdbcLevel() {
        return jdbcLevel;
    }
}
