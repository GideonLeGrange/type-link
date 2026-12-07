package me.legrange.typelink;

import me.legrange.typelink.sql.structure.SqlDelete;
import me.legrange.typelink.sql.structure.SqlQuery;
import me.legrange.typelink.sql.structure.SqlUpdate;

import java.sql.SQLException;
import java.util.List;
import java.util.function.Function;

import static me.legrange.typelink.sql.parser.QueryParser.parseChain;
import static me.legrange.typelink.sql.parser.QueryParser.parseDelete;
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
