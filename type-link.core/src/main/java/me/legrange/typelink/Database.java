package me.legrange.typelink;

import me.legrange.typelink.sql.structure.SqlDelete;
import me.legrange.typelink.sql.structure.SqlInsert;
import me.legrange.typelink.sql.structure.SqlQuery;
import me.legrange.typelink.sql.structure.SqlTableColumn;
import me.legrange.typelink.sql.structure.SqlUpdate;

import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;

import static me.legrange.typelink.sql.parser.QueryParser.parseChain;
import static me.legrange.typelink.sql.parser.QueryParser.parseColumn;
import static me.legrange.typelink.sql.parser.QueryParser.parseDelete;
import static me.legrange.typelink.sql.parser.QueryParser.parseInsert;
import static me.legrange.typelink.sql.parser.QueryParser.parseUpdate;
import static me.legrange.typelink.sql.unpack.Unpack.unpack;

public abstract class Database<O> {

    private final TableMapper<O> mapper;

    protected Database(TableMapper<O> mapper) {
        this.mapper = mapper;
    }

    public final  <T1 extends O> From1<T1> from(Class<T1> type) {
        return new FromLink1<>(this, type);
    }

    public final <T1 extends O, T2 extends O> From2<T1, T2> from(Class<T1> type1, Class<T2> type2) {
        return new FromLink2<>(this, type1, type2);
    }

    public final <T1 extends O, T2 extends O, T3 extends O> From3<T1, T2, T3> from(Class<T1> type1, Class<T2> type2, Class<T3> type3) {
        return new FromLink3<>(this, type1, type2, type3);
    }

    public final <T1 extends O, T2 extends O, T3 extends O, T4 extends O> From4<T1, T2, T3, T4> from(Class<T1> type1, Class<T2> type2, Class<T3> type3, Class<T4> type4) {
        return new FromLink4<>(this, type1, type2, type3, type4);
    }

    /**
     * Runs {@code work} on a single connection inside one transaction at the connection's default isolation level.
     * See {@link #transaction(Isolation, Function)}.
     */
    public final <R> R transaction(Function<? super Database<O>, ? extends R> work) {
        return transaction(Isolation.DEFAULT, work);
    }

    /**
     * Runs {@code work} on a single connection inside one transaction. The database handed to {@code work} is the
     * only one that takes part: queries built from this database object, not from the one handed to {@code work},
     * still borrow their own connections and are outside the transaction.
     *
     * <p>The transaction commits when {@code work} returns and rolls back when it throws; the exception is
     * rethrown unchanged. Calling {@code transaction} on the database handed to {@code work} joins the running
     * transaction instead of starting another, and the {@code isolation} argument of such a joined call is ignored.
     * If a joined call fails and the caller catches the exception instead of letting it propagate, the transaction is
     * doomed: further queries throw {@link QueryException} with the original failure as the cause, and when the
     * outermost {@code work} returns the transaction is rolled back and a {@link QueryException} is thrown instead
     * of committing.
     *
     * <p>The handed-out database stops working once the transaction ends and then throws
     * {@link IllegalStateException}, so a query that escaped the callback fails loudly instead of using a connection
     * that has already gone back to the pool.
     *
     * @throws UnsupportedOperationException if this database does not talk to a real connection
     */
    public <R> R transaction(Isolation isolation, Function<? super Database<O>, ? extends R> work) {
        throw new UnsupportedOperationException("This database does not support transactions");
    }

    /**
     * Inserts one row, writing every column the mapper knows for its class, and returns the number of rows inserted
     * (1). Use {@link #insertGenerating} when the database makes a column's value, such as an auto-increment key.
     *
     * <p>Outside a {@link #transaction} it runs in a transaction of its own, so it is committed whatever auto-commit
     * state the connection arrives in.
     *
     * @throws UnsupportedOperationException if the mapper cannot read column values from objects
     */
    public final <T extends O> int insert(T row) {
        return insertAll(List.of(row));
    }

    /**
     * Inserts several rows in one batch and returns the number of rows inserted. They all go in one transaction, so
     * either every row is inserted or none is. An empty collection inserts nothing and runs no SQL.
     */
    public final <T extends O> int insertAll(Collection<? extends T> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        try {
            return executeInsert(rows.stream().map(row -> parseInsert((O) row, mapper, null)).toList());
        } catch (SQLException e) {
            throw new QueryException(e.getMessage(), e);
        }
    }

    /**
     * Inserts one row without the column {@code generated}, lets the database make that column's value, and returns
     * the row as it now is, with the generated value filled in.
     *
     * <pre>{@code
     * var saved = db.insertGenerating(new Invoice(null, clientId, dueDate), Invoice::id);
     * saved.id();   // the key the database chose
     * }</pre>
     *
     * <p>The value comes back through JDBC's generated keys, which every supported database provides. The column's
     * value in {@code row} is ignored, so it can be {@code null}. The row is not changed: a new object is made from
     * it by the mapper.
     *
     * @param generated a method reference naming the generated column
     */
    public final <T extends O, K> T insertGenerating(T row, SelectFunction1<T, K> generated) {
        @SuppressWarnings("unchecked") var type = (Class<? extends O>) row.getClass();
        var column = parseColumn(generated, type, mapper);
        try {
            var key = executeInsertGenerating(parseInsert((O) row, mapper, column.name()), column);
            var values = new LinkedHashMap<String, Object>();
            // assemble() expects what a result set holds, in which an enum is its name
            mapper.disassemble((O) row).forEach((name, value) -> values.put(name, value instanceof Enum<?> e ? e.name() : value));
            values.put(column.name(), key);
            @SuppressWarnings("unchecked") var saved = (T) mapper.assemble(type, values);
            return saved;
        } catch (SQLException e) {
            throw new QueryException(e.getMessage(), e);
        }
    }

    /** Deletes the rows the chain's {@code WHERE} matches and returns how many there were. */
    final int delete(Link chain) {
        try {
            return executeDelete(parseDelete(chain, mapper));
        } catch (SQLException e) {
            throw new QueryException(e.getMessage(), e);
        }
    }

    /** Changes the rows the chain's {@code WHERE} matches as its assignments say, and returns how many there were. */
    final int update(Link chain) {
        try {
            return executeUpdate(parseUpdate(chain, mapper));
        } catch (SQLException e) {
            throw new QueryException(e.getMessage(), e);
        }
    }

    final <T> List<T> list(SelectionLink link) {
        try {
            //noinspection unchecked
            return (List<T>) query(link);
        } catch (SQLException e) {
            throw new QueryException(e.getMessage(), e);
        }
    }

    final <T> T object(SelectionLink link) {
        try {
            //noinspection unchecked
            return (T) query(link).getFirst();
        } catch (SQLException e) {
            throw new QueryException(e.getMessage(), e);
        }
    }

    private List<?> query(SelectionLink link) throws SQLException {
        return unpack(query(parseChain(link, mapper)), mapper, link);
    }

    protected abstract List<List<?>> query(SqlQuery query) throws SQLException;

    /**
     * Runs one {@code INSERT} per element; all have the same SQL text.
     *
     * @return the number of rows inserted
     * @throws UnsupportedOperationException if this database does not talk to a real connection
     */
    protected int executeInsert(List<SqlInsert> inserts) throws SQLException {
        throw new UnsupportedOperationException("This database does not support insert");
    }

    /**
     * Runs an {@code INSERT} that leaves {@code generated} out, and returns the value the database made for it,
     * as an instance of the column's Java type.
     *
     * @throws UnsupportedOperationException if this database does not talk to a real connection
     */
    protected Object executeInsertGenerating(SqlInsert insert, SqlTableColumn generated) throws SQLException {
        throw new UnsupportedOperationException("This database does not support insert");
    }

    /**
     * Runs a {@code DELETE}.
     *
     * @return the number of rows deleted
     * @throws UnsupportedOperationException if this database does not talk to a real connection
     */
    protected int executeDelete(SqlDelete delete) throws SQLException {
        throw new UnsupportedOperationException("This database does not support delete");
    }

    /**
     * Runs an {@code UPDATE}.
     *
     * @return the number of rows changed
     * @throws UnsupportedOperationException if this database does not talk to a real connection
     */
    protected int executeUpdate(SqlUpdate update) throws SQLException {
        throw new UnsupportedOperationException("This database does not support update");
    }

    protected final TableMapper<O> mapper() {
        return mapper;
    }

}
