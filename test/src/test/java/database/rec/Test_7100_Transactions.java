package database.rec;

import me.legrange.typelink.Database;
import me.legrange.typelink.Isolation;
import me.legrange.typelink.QueryException;
import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The transaction API of the v2 branch, exercised against H2 only. The library cannot write, so what is observable
 * is which connection a query uses and what the library does to that connection: the connection supplier here hands
 * out recording proxies, and the tests assert on the calls they saw.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7100_Transactions {

    private static final String URL = "jdbc:h2:mem:transactions;DB_CLOSE_DELAY=-1";

    public record Item(Integer id, String name) {
    }

    private static Connection keepAlive;
    private static final List<String> calls = new ArrayList<>();
    private static final AtomicInteger borrowed = new AtomicInteger();
    private static SqlDatabase<Record> db;

    @BeforeAll
    static void setUp() throws SQLException {
        keepAlive = DriverManager.getConnection(URL);
        try (var statement = keepAlive.createStatement()) {
            statement.execute("CREATE TABLE Item (id INT, name VARCHAR(50))");
            statement.execute("INSERT INTO Item (id, name) VALUES (1, 'one'), (2, 'two')");
        }
        db = new SqlDatabase<>(Test_7100_Transactions::recording, TableMapper.RECORD_MAPPER);
    }

    @AfterAll
    static void tearDown() throws SQLException {
        keepAlive.close();
    }

    /** A real connection wrapped so the calls that matter are noted, in order. */
    private static Connection recording() {
        borrowed.incrementAndGet();
        try {
            var real = DriverManager.getConnection(URL);
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (_, method, args) -> {
                        switch (method.getName()) {
                            case "commit", "rollback", "close" -> calls.add(method.getName());
                            case "setAutoCommit" -> calls.add("autoCommit=" + args[0]);
                            default -> {
                            }
                        }
                        try {
                            return method.invoke(real, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private static void reset() {
        calls.clear();
        borrowed.set(0);
    }

    @Test
    public void withoutATransactionEveryQueryBorrowsItsOwnConnection() {
        reset();
        db.from(Item.class).list();
        db.from(Item.class).list();
        db.from(Item.class).list();
        assertThat(borrowed.get()).isGreaterThanOrEqualTo(3);
    }

    @Test
    public void allQueriesInATransactionShareOneConnection() {
        db.from(Item.class).list(); // resolves the identifier quoter, which borrows once
        reset();
        var total = db.transaction(tx -> {
            tx.from(Item.class).list();
            tx.from(Item.class).where(i -> i.id() == 1).list();
            return tx.from(Item.class).list().size();
        });
        assertThat(total).isEqualTo(2);
        assertThat(borrowed.get()).isEqualTo(1);
    }

    @Test
    public void aTransactionCommitsOnReturnAndRestoresTheConnection() {
        db.from(Item.class).list();
        reset();
        db.transaction(tx -> tx.from(Item.class).list());
        assertThat(calls).containsExactly("autoCommit=false", "commit", "autoCommit=true", "close");
    }

    @Test
    public void aTransactionRollsBackAndRethrowsTheSameException() {
        db.from(Item.class).list();
        reset();
        var boom = new IllegalArgumentException("boom");
        assertThatThrownBy(() -> db.transaction(tx -> {
            tx.from(Item.class).list();
            throw boom;
        })).isSameAs(boom);
        assertThat(calls).containsExactly("autoCommit=false", "rollback", "autoCommit=true", "close");
    }

    @Test
    public void aNestedTransactionJoinsTheRunningOne() {
        db.from(Item.class).list();
        reset();
        db.transaction(tx -> tx.transaction(inner -> {
            assertThat(inner).isSameAs(tx);
            return inner.from(Item.class).list();
        }));
        assertThat(borrowed.get()).isEqualTo(1);
        assertThat(calls).containsOnlyOnce("commit");
    }

    @Test
    public void aDatabaseThatEscapesTheTransactionRefusesToRun() {
        db.from(Item.class).list();
        Database<Record> escaped = db.transaction(tx -> tx);
        assertThatThrownBy(() -> escaped.from(Item.class).list())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("transaction has ended");
    }

    @Test
    public void aRepeatableReadTransactionDoesNotSeeRowsCommittedMeanwhile() throws SQLException {
        var before = db.transaction(Isolation.REPEATABLE_READ, tx -> {
            var first = tx.from(Item.class).list().size();
            try (var other = DriverManager.getConnection(URL); var st = other.createStatement()) {
                st.execute("INSERT INTO Item (id, name) VALUES (99, 'late')");
            } catch (SQLException e) {
                throw new QueryException(e.getMessage(), e);
            }
            return first + ":" + tx.from(Item.class).list().size();
        });
        try (var st = keepAlive.createStatement()) {
            st.execute("DELETE FROM Item WHERE id = 99");
        }
        assertThat(before).isEqualTo("2:2");
    }

    @Test
    public void aSwallowedNestedFailureRollsTheTransactionBackInsteadOfCommitting() {
        db.from(Item.class).list();
        reset();
        var cause = new IllegalArgumentException("nested boom");
        assertThatThrownBy(() -> db.transaction(tx -> {
            try {
                tx.transaction(inner -> {
                    throw cause;
                });
            } catch (IllegalArgumentException ignored) {
                // the caller carries on as if nothing happened
            }
            return "done";
        })).isInstanceOf(QueryException.class)
                .hasMessageContaining("nested transaction failed")
                .hasCause(cause);
        assertThat(calls).containsExactly("autoCommit=false", "rollback", "autoCommit=true", "close");
    }

    @Test
    public void queriesAfterASwallowedNestedFailureAreRefused() {
        db.from(Item.class).list();
        var cause = new IllegalArgumentException("nested boom");
        var refused = new ArrayList<Throwable>();
        assertThatThrownBy(() -> db.transaction(tx -> {
            try {
                tx.transaction(inner -> {
                    throw cause;
                });
            } catch (IllegalArgumentException ignored) {
                // swallowed
            }
            try {
                tx.from(Item.class).list();
            } catch (QueryException e) {
                refused.add(e);
            }
            return null;
        })).isInstanceOf(QueryException.class);
        assertThat(refused).singleElement().satisfies(e -> {
            assertThat(e).hasMessageContaining("cannot be used further");
            assertThat(e).hasCause(cause);
        });
    }

    @Test
    public void aNestedFailureThatPropagatesIsRethrownUnchanged() {
        db.from(Item.class).list();
        reset();
        var cause = new IllegalArgumentException("nested boom");
        assertThatThrownBy(() -> db.transaction(tx -> tx.transaction(inner -> {
            throw cause;
        }))).isSameAs(cause);
        assertThat(calls).containsExactly("autoCommit=false", "rollback", "autoCommit=true", "close");
    }
}
