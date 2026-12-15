package me.legrange.typelink.builder;

import me.legrange.typelink.Database;
import me.legrange.typelink.IdentifierMode;
import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;
import me.legrange.typelink.sql.generator.Dialect;

import java.sql.Connection;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.function.Supplier;

public final class WithMapper<O> {

    private final TableMapper<O> mapper;
    private final Supplier<Connection> connectionSupplier;
    private final IdentifierMode identifierMode;
    private final Dialect dialect;
    private final ZoneOffset instantZone;

    WithMapper(Supplier<Connection> connectionSupplier, TableMapper<O> mapper) {
        this(connectionSupplier, mapper, IdentifierMode.AUTO, null, ZoneOffset.UTC);
    }

    private WithMapper(Supplier<Connection> connectionSupplier, TableMapper<O> mapper, IdentifierMode identifierMode,
                       Dialect dialect, ZoneOffset instantZone) {
        this.connectionSupplier = connectionSupplier;
        this.mapper = mapper;
        this.identifierMode = identifierMode;
        this.dialect = dialect;
        this.instantZone = instantZone;
    }

    /**
     * How table and column names are written into the generated SQL. The default is
     * {@link IdentifierMode#AUTO}: quote only names that cannot be written bare, such as reserved
     * words.
     */
    public WithMapper<O> identifiers(IdentifierMode mode) {
        return new WithMapper<>(connectionSupplier, mapper, mode, dialect, instantZone);
    }

    /**
     * Where the generated SQL differs for the database in use; see {@link Dialect}. Without this, the dialect is
     * detected from the database's metadata the first time it is needed ({@link Dialect#detect}): {@link Dialect#H2},
     * {@link Dialect#MARIADB} for MariaDB and MySQL, {@link Dialect#POSTGRESQL}, or {@link Dialect#DEFAULT} for any
     * other database. Name {@code Dialect.DEFAULT} here to keep the SQL type-link wrote before 2.1.
     */
    public WithMapper<O> dialect(Dialect dialect) {
        return new WithMapper<>(connectionSupplier, mapper, identifierMode, dialect, instantZone);
    }

    /**
     * The zone whose wall-clock time an {@code Instant} (or {@code java.util.Date}) is stored as, in a column without a
     * time zone: MariaDB and MySQL {@code DATETIME}, H2 and PostgreSQL {@code TIMESTAMP [WITHOUT TIME ZONE]}. Values
     * are bound and read back in this zone, and {@code getEpochSecond()} and {@code toEpochMilli()} are counted in it,
     * so none of them depends on the JVM's zone or the database session's. The default is {@link ZoneOffset#UTC}.
     *
     * <p>It is an offset rather than a region such as {@code Europe/Paris}: with summer time, one wall-clock hour a
     * year would stand for two instants, and counting epoch seconds in SQL would need the database's time-zone tables.
     *
     * <p>Up to 2.1 the JVM's default zone was used for binding and reading, and the session's for epoch counts.
     */
    public WithMapper<O> instantZone(ZoneOffset zone) {
        return new WithMapper<>(connectionSupplier, mapper, identifierMode, dialect, Objects.requireNonNull(zone, "zone"));
    }

    /** Shorthand for {@code identifiers(IdentifierMode.ALWAYS)}. */
    public WithMapper<O> quoteIdentifiers() {
        return identifiers(IdentifierMode.ALWAYS);
    }

    public Database<O> build() {
        return new SqlDatabase<>(connectionSupplier, mapper, identifierMode, dialect, instantZone);
    }
}
