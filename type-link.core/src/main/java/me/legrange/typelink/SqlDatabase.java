package me.legrange.typelink;

import me.legrange.typelink.sql.generator.Dialect;
import me.legrange.typelink.sql.generator.IdentifierQuoter;
import me.legrange.typelink.sql.generator.SqlFragment;
import me.legrange.typelink.sql.structure.SqlColumn;
import me.legrange.typelink.sql.structure.SqlDelete;
import me.legrange.typelink.sql.structure.SqlInsert;
import me.legrange.typelink.sql.structure.SqlQuery;
import me.legrange.typelink.sql.structure.SqlTableColumn;
import me.legrange.typelink.sql.structure.SqlUpdate;
import me.legrange.typelink.sql.unpack.Readers;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

import static me.legrange.typelink.sql.generator.SqlGenerator.generate;
import static me.legrange.typelink.sql.generator.SqlGenerator.generateDelete;
import static me.legrange.typelink.sql.generator.SqlGenerator.generateInsert;
import static me.legrange.typelink.sql.unpack.ResultSetFunctions.getDeclaredColumnReader;
import static me.legrange.typelink.sql.generator.SqlGenerator.generateUpdate;

public final class SqlDatabase<O> extends Database<O>{

    /**
     * Every statement, with its bound values, is logged here at {@code DEBUG} before it runs. {@code System.Logger}
     * goes to java.util.logging unless the application routes it elsewhere (SLF4J and Log4j both can), which keeps the
     * library free of a logging dependency.
     */
    private static final Logger LOG = System.getLogger(SqlDatabase.class.getName());

    private final Supplier<Connection> connectionSupplier;
    private final IdentifierMode identifierMode;
    /** {@code null} until it is detected, when the caller named none; see {@link #dialect()}. */
    private volatile Dialect dialect;
    private volatile IdentifierQuoter quoter;
    /** The zone whose wall-clock time an instant is stored as; see {@link #bindable}. */
    private final ZoneOffset instantZone;
    /** Set for the database handed to a transaction's work: it is bound to the transaction's one connection. */
    private final TransactionState transaction;

    /**
     * What a running transaction knows about itself. {@code failure} holds the first failure of a nested
     * {@link #transaction} call that the caller then caught and ignored. Such a transaction is doomed: the nested work
     * may have done half of its job, so committing the rest would leave the data in a state no code path intended.
     * The same rule exists in ObjDB's {@code SqlApi.inTransaction}.
     */
    private static final class TransactionState {
        final AtomicBoolean open = new AtomicBoolean(true);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
    }

    public SqlDatabase(Supplier<Connection> connectionSupplier, TableMapper<O> mapper) {
        this(connectionSupplier, mapper, IdentifierMode.AUTO);
    }

    /**
     * The dialect is detected from the database's metadata on first use; see {@link Dialect#detect}.
     *
     * @param identifierMode how table and column names are written into SQL; see {@link IdentifierMode}
     */
    public SqlDatabase(Supplier<Connection> connectionSupplier, TableMapper<O> mapper, IdentifierMode identifierMode) {
        this(connectionSupplier, mapper, identifierMode, null);
    }

    /**
     * @param dialect the places where the generated SQL differs for this database; see {@link Dialect}. With
     *                {@code null}, it is detected from the database's metadata on first use.
     */
    public SqlDatabase(Supplier<Connection> connectionSupplier, TableMapper<O> mapper, IdentifierMode identifierMode,
                       Dialect dialect) {
        this(connectionSupplier, mapper, identifierMode, dialect, ZoneOffset.UTC);
    }

    /**
     * @param instantZone the zone whose wall-clock time an {@link Instant} (or {@link java.util.Date}) is stored as in
     *                    a column without a time zone, and read back as; see {@code WithMapper.instantZone}
     */
    public SqlDatabase(Supplier<Connection> connectionSupplier, TableMapper<O> mapper, IdentifierMode identifierMode,
                       Dialect dialect, ZoneOffset instantZone) {
        this(connectionSupplier, mapper, identifierMode, dialect, instantZone, null, null);
    }

    private SqlDatabase(Supplier<Connection> connectionSupplier, TableMapper<O> mapper, IdentifierMode identifierMode,
                        Dialect dialect, ZoneOffset instantZone, IdentifierQuoter quoter, TransactionState transaction) {
        super(mapper);
        this.connectionSupplier = connectionSupplier;
        this.identifierMode = identifierMode;
        this.dialect = dialect;
        this.instantZone = java.util.Objects.requireNonNull(instantZone, "instantZone");
        this.quoter = quoter;
        this.transaction = transaction;
    }

    @Override
    public <R> R transaction(Isolation isolation, Function<? super Database<O>, ? extends R> work) {
        if (transaction != null) {
            try {
                return work.apply(this);
            } catch (Throwable t) {
                // Only the first failure is kept: it is the cause, whatever a later one adds.
                transaction.failure.compareAndSet(null, t);
                throw t;
            }
        }
        Connection con;
        boolean autoCommit;
        int level;
        try {
            // The quoter is resolved before the transaction opens, on its own short-lived connection, so that
            // asking the driver for metadata is not part of what the caller's work does.
            var resolved = quoter();
            var resolvedDialect = dialect();
            con = getConnection();
            try {
                autoCommit = con.getAutoCommit();
                level = con.getTransactionIsolation();
                con.setAutoCommit(false);
                if (isolation != Isolation.DEFAULT) {
                    con.setTransactionIsolation(isolation.jdbcLevel());
                }
            } catch (SQLException e) {
                closeQuietly(con);
                throw e;
            }
            var state = new TransactionState();
            var tx = new SqlDatabase<>(() -> pinned(con, state), mapper(), identifierMode, resolvedDialect, instantZone, resolved, state);
            try {
                R result;
                try {
                    result = work.apply(tx);
                } catch (Throwable t) {
                    state.open.set(false);
                    try {
                        con.rollback();
                    } catch (SQLException rollbackFailure) {
                        t.addSuppressed(rollbackFailure);
                    }
                    throw t;
                }
                state.open.set(false);
                var hidden = state.failure.get();
                if (hidden != null) {
                    var doomed = new QueryException("Transaction rolled back: a nested transaction failed and its "
                            + "failure was not propagated to the outer transaction", hidden);
                    try {
                        con.rollback();
                    } catch (SQLException rollbackFailure) {
                        doomed.addSuppressed(rollbackFailure);
                    }
                    throw doomed;
                }
                try {
                    con.commit();
                } catch (SQLException e) {
                    try {
                        con.rollback();
                    } catch (SQLException rollbackFailure) {
                        e.addSuppressed(rollbackFailure);
                    }
                    throw e;
                }
                return result;
            } finally {
                state.open.set(false);
                // The connection may belong to a pool, so leave it as it was found.
                try {
                    con.setAutoCommit(autoCommit);
                    con.setTransactionIsolation(level);
                } catch (SQLException ignored) {
                    // Nothing useful to do: the connection is being given back either way.
                }
                closeQuietly(con);
            }
        } catch (SQLException e) {
            throw new QueryException(e.getMessage(), e);
        }
    }

    private static void closeQuietly(Connection con) {
        try {
            con.close();
        } catch (SQLException ignored) {
            // Nothing useful to do.
        }
    }

    /**
     * The transaction's connection as the library's own queries see it. {@code close()} does nothing, because every
     * query closes the connection it borrowed (try-with-resources) and the transaction must outlive each one. Once
     * the transaction has ended every call is refused, so a query that escaped the callback cannot reach a
     * connection that is no longer ours.
     */
    private static Connection pinned(Connection con, TransactionState state) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (_, method, args) -> {
                    if (!state.open.get()) {
                        throw new IllegalStateException("The transaction has ended; this database can no longer be used");
                    }
                    var hidden = state.failure.get();
                    if (hidden != null) {
                        throw new QueryException("This transaction already failed in a nested transaction and cannot "
                                + "be used further", hidden);
                    }
                    if (method.getName().equals("close")) {
                        return null;
                    }
                    try {
                        return method.invoke(con, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    public List<List<?>> query(SqlQuery query) throws SQLException {
        return readFromSql(generate(query, quoter(), dialect(), instantZone), query.select().columns());
    }

    @Override
    protected int executeDelete(SqlDelete delete) throws SQLException {
        return change(generateDelete(delete, quoter(), dialect(), instantZone));
    }

    @Override
    protected int executeUpdate(SqlUpdate update) throws SQLException {
        return change(generateUpdate(update, quoter(), dialect(), instantZone));
    }

    /**
     * Outside a {@link #transaction} a change runs in a transaction of its own, so it is committed whatever
     * auto-commit state the supplier's connections arrive in. Inside one it simply joins.
     */
    private int change(SqlFragment fragment) throws SQLException {
        return write(db -> db.update(fragment));
    }

    @Override
    protected int executeInsert(List<SqlInsert> inserts) throws SQLException {
        var quoter = quoter();
        var dialect = dialect();
        var fragments = inserts.stream().map(insert -> generateInsert(insert, quoter, dialect, instantZone)).toList();
        return write(db -> db.insertBatch(fragments));
    }

    @Override
    protected Object executeInsertWithKey(SqlInsert insert, SqlTableColumn generated) throws SQLException {
        var fragment = generateInsert(insert, quoter(), dialect(), instantZone);
        return write(db -> db.insertReadingKey(fragment, generated));
    }

    @FunctionalInterface
    private interface Write<O, R> {
        R run(SqlDatabase<O> db) throws SQLException;
    }

    /** Runs {@code work} in the running transaction, or in one of its own when there is none; see {@link #change}. */
    private <R> R write(Write<O, R> work) throws SQLException {
        if (transaction != null) {
            return work.run(this);
        }
        return transaction(tx -> {
            try {
                //noinspection unchecked
                return work.run((SqlDatabase<O>) tx);
            } catch (SQLException e) {
                throw new QueryException(e.getMessage(), e);
            }
        });
    }

    /** All the fragments are for the same statement, so it is prepared once and each row's values are batched. */
    private int insertBatch(List<SqlFragment> fragments) throws SQLException {
        try (var con = getConnection();
             var stmt = con.prepareStatement(fragments.getFirst().sql())) {
            for (var fragment : fragments) {
                log(fragment);
                bind(stmt, fragment.params());
                stmt.addBatch();
            }
            var inserted = 0;
            for (var count : stmt.executeBatch()) {
                // some drivers cannot say how many rows a batched statement changed, only that it succeeded
                inserted += count == Statement.SUCCESS_NO_INFO ? 1 : count;
            }
            return inserted;
        }
    }

    private Object insertReadingKey(SqlFragment fragment, SqlTableColumn generated) throws SQLException {
        try (var con = getConnection();
             var stmt = con.prepareStatement(fragment.sql(), Statement.RETURN_GENERATED_KEYS)) {
            log(fragment);
            bind(stmt, fragment.params());
            stmt.executeUpdate();
            try (var keys = stmt.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("The database returned no generated key for column " + generated.name());
                }
                return getDeclaredColumnReader(generated.type(), instantZone).read(keys, keyIndex(keys, generated.name()));
            }
        }
    }

    /**
     * Drivers disagree about what a generated-keys result holds: H2 and MariaDB give just the key (MariaDB labels it
     * something of its own), PostgreSQL gives every column of the row. A single column is the key whatever it is
     * called; with several, it is the one with the column's name.
     */
    private static int keyIndex(ResultSet keys, String column) throws SQLException {
        var meta = keys.getMetaData();
        if (meta.getColumnCount() == 1) {
            return 1;
        }
        for (var i = 1; i <= meta.getColumnCount(); i++) {
            if (meta.getColumnLabel(i).equalsIgnoreCase(column)) {
                return i;
            }
        }
        throw new SQLException("The generated keys have no column " + column);
    }

    private int update(SqlFragment fragment) throws SQLException {
        try (var con = getConnection();
             var stmt = con.prepareStatement(fragment.sql())) {
            log(fragment);
            bind(stmt, fragment.params());
            return stmt.executeUpdate();
        }
    }

    /**
     * The dialect the caller named, or else the one {@link Dialect#detect} picks for the database. Detection asks the
     * driver once, on a connection of its own, and the answer is kept; two threads that race may both ask, and get the
     * same answer.
     */
    private Dialect dialect() throws SQLException {
        var d = dialect;
        if (d == null) {
            try (var con = getConnection()) {
                d = Dialect.detect(con.getMetaData());
            }
            dialect = d;
        }
        return d;
    }

    private IdentifierQuoter quoter() throws SQLException {
        if (identifierMode == IdentifierMode.NEVER) {
            return IdentifierQuoter.NONE;
        }
        var q = quoter;
        if (q == null) {
            try (var con = getConnection()) {
                q = IdentifierQuoter.forMode(identifierMode, con.getMetaData().getIdentifierQuoteString());
            }
            quoter = q;
        }
        return q;
    }

    private static void log(SqlFragment fragment) {
        if (LOG.isLoggable(Level.DEBUG)) {
            LOG.log(Level.DEBUG, "{0} {1}", fragment.sql(), fragment.params());
        }
    }

    private List<List<?>> readFromSql(SqlFragment fragment, SqlColumn column) throws SQLException {
        try (var con = getConnection();
             var stmt = con.prepareStatement(fragment.sql())) {
            log(fragment);
            bind(stmt, fragment.params());
            try (var rs = stmt.executeQuery()) {
                var readers = Readers.getReaders(mapper(), column, instantZone);
                var raw = new ArrayList<List<?>>();
                while (rs.next()) {
                    raw.add(readers.stream().map(reader -> reader.unpack(rs)).toList());
                }
                return raw;
            }
        }
    }

    private void bind(PreparedStatement stmt, List<Object> params) throws SQLException {
        for (var i = 0; i < params.size(); i++) {
            stmt.setObject(i + 1, bindable(params.get(i)));
        }
    }

    /**
     * An {@link Instant}, and a plain {@link java.util.Date}, which is one too, is bound as its wall-clock time in the
     * instant zone, as a {@link LocalDateTime}. Neither has an SQL type of its own, and a column without a time zone
     * holds a wall-clock time, so the zone is what makes the stored value mean one instant.
     *
     * <p>Up to 2.1 they were bound as {@code Timestamp.from(instant)}, which JDBC turns into the wall-clock time in the
     * JVM's default zone. The same instant was then stored differently on machines in different zones, compared wrongly
     * against data written by anything else that keeps a fixed zone (HeliORM writes UTC), and disagreed with the epoch
     * counts, which read the column in the session's zone. A {@code LocalDateTime} has no zone for a driver to apply.
     */
    private Object bindable(Object param) {
        if (param instanceof java.util.Date date
                && !(param instanceof java.sql.Date) && !(param instanceof java.sql.Time) && !(param instanceof java.sql.Timestamp)) {
            return LocalDateTime.ofInstant(date.toInstant(), instantZone);
        }
        if (param instanceof Instant instant) {
            return LocalDateTime.ofInstant(instant, instantZone);
        }
        if (param instanceof java.sql.Timestamp timestamp) {
            // JDBC's own type keeps JDBC's meaning - its wall-clock time in the JVM's zone, as setTimestamp without a
            // Calendar stores it - but is bound as that wall-clock time, because H2 otherwise shifts it by the
            // difference between the JVM's zone and the session's.
            return timestamp.toLocalDateTime();
        }
        return param;
    }

    private Connection getConnection() {
        return connectionSupplier.get();
    }

}
