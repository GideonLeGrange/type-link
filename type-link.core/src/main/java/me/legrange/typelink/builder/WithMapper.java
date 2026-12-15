package me.legrange.typelink.builder;

import me.legrange.typelink.Database;
import me.legrange.typelink.IdentifierMode;
import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;
import me.legrange.typelink.sql.generator.Dialect;

import java.sql.Connection;
import java.util.function.Supplier;

public final class WithMapper<O> {

    private final TableMapper<O> mapper;
    private final Supplier<Connection> connectionSupplier;
    private final IdentifierMode identifierMode;
    private final Dialect dialect;

    WithMapper(Supplier<Connection> connectionSupplier, TableMapper<O> mapper) {
        this(connectionSupplier, mapper, IdentifierMode.AUTO, null);
    }

    private WithMapper(Supplier<Connection> connectionSupplier, TableMapper<O> mapper, IdentifierMode identifierMode,
                       Dialect dialect) {
        this.connectionSupplier = connectionSupplier;
        this.mapper = mapper;
        this.identifierMode = identifierMode;
        this.dialect = dialect;
    }

    /**
     * How table and column names are written into the generated SQL. The default is
     * {@link IdentifierMode#AUTO}: quote only names that cannot be written bare, such as reserved
     * words.
     */
    public WithMapper<O> identifiers(IdentifierMode mode) {
        return new WithMapper<>(connectionSupplier, mapper, mode, dialect);
    }

    /**
     * Where the generated SQL differs for the database in use; see {@link Dialect}. Without this, the dialect is
     * detected from the database's metadata the first time it is needed ({@link Dialect#detect}): {@link Dialect#H2},
     * {@link Dialect#MARIADB} for MariaDB and MySQL, {@link Dialect#POSTGRESQL}, or {@link Dialect#DEFAULT} for any
     * other database. Name {@code Dialect.DEFAULT} here to keep the SQL type-link wrote before 2.1.
     */
    public WithMapper<O> dialect(Dialect dialect) {
        return new WithMapper<>(connectionSupplier, mapper, identifierMode, dialect);
    }

    /** Shorthand for {@code identifiers(IdentifierMode.ALWAYS)}. */
    public WithMapper<O> quoteIdentifiers() {
        return identifiers(IdentifierMode.ALWAYS);
    }

    public Database<O> build() {
        return new SqlDatabase<>(connectionSupplier, mapper, identifierMode, dialect);
    }
}
