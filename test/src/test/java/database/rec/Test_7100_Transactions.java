package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import me.legrange.typelink.Database;
import me.legrange.typelink.Isolation;
import me.legrange.typelink.QueryException;
import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;

import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static database.testing.WriteSupport.execute;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The transaction API, on every database the suite runs on. The library cannot do much that is visible inside a
 * transaction by itself, so what is observable is which connection a query uses and what the library does to that
 * connection: the connection supplier here hands out recording proxies over pooled connections, and the tests assert
 * on the calls they saw.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7100_Transactions extends DatabaseTest {

    public record Item(Integer id, String name) {
    }

    private static final List<String> calls = new ArrayList<>();
    private static final AtomicInteger borrowed = new AtomicInteger();

    @BeforeEach
    void rebuild(TestDatabase testDb) {
        execute(testDb,
                "DROP TABLE IF EXISTS Item",
                "CREATE TABLE Item (id INT, name VARCHAR(50))",
                "INSERT INTO Item (id, name) VALUES (1, 'one'), (2, 'two')");
        reset();
    }

    /** A database over {@code testDb} whose connections are recorded. */
    private static SqlDatabase<Record> recorded(TestDatabase testDb) {
        return new SqlDatabase<>(() -> recording(testDb), TableMapper.RECORD_MAPPER);
    }

    /** A pooled connection wrapped so the calls that matter are noted, in order. */
    private static java.sql.Connection recording(TestDatabase testDb) {
        borrowed.incrementAndGet();
        try {
            var real = testDb.getConnection();
            return (java.sql.Connection) Proxy.newProxyInstance(java.sql.Connection.class.getClassLoader(), new Class<?>[]{java.sql.Connection.class},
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

    @TestTemplate
    public void withoutATransactionEveryQueryBorrowsItsOwnConnection(TestDatabase testDb) {
        var db = recorded(testDb);
        reset();
        db.from(Item.class).list();
        db.from(Item.class).list();
        db.from(Item.class).list();
        assertThat(borrowed.get()).isGreaterThanOrEqualTo(3);
    }

    @TestTemplate
    public void allQueriesInATransactionShareOneConnection(TestDatabase testDb) {
        var db = recorded(testDb);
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

    @TestTemplate
    public void aTransactionCommitsOnReturnAndRestoresTheConnection(TestDatabase testDb) {
        var db = recorded(testDb);
        db.from(Item.class).list();
        reset();
        db.transaction(tx -> tx.from(Item.class).list());
        assertThat(calls).containsExactly("autoCommit=false", "commit", "autoCommit=true", "close");
    }

    @TestTemplate
    public void aTransactionRollsBackAndRethrowsTheSameException(TestDatabase testDb) {
        var db = recorded(testDb);
        db.from(Item.class).list();
        reset();
        var boom = new IllegalArgumentException("boom");
        assertThatThrownBy(() -> db.transaction(tx -> {
            tx.from(Item.class).list();
            throw boom;
        })).isSameAs(boom);
        assertThat(calls).containsExactly("autoCommit=false", "rollback", "autoCommit=true", "close");
    }

    @TestTemplate
    public void aNestedTransactionJoinsTheRunningOne(TestDatabase testDb) {
        var db = recorded(testDb);
        db.from(Item.class).list();
        reset();
        db.transaction(tx -> tx.transaction(inner -> {
            assertThat(inner).isSameAs(tx);
            return inner.from(Item.class).list();
        }));
        assertThat(borrowed.get()).isEqualTo(1);
        assertThat(calls).containsOnlyOnce("commit");
    }

    @TestTemplate
    public void aDatabaseThatEscapesTheTransactionRefusesToRun(TestDatabase testDb) {
        var db = recorded(testDb);
        db.from(Item.class).list();
        Database<Record> escaped = db.transaction(tx -> tx);
        assertThatThrownBy(() -> escaped.from(Item.class).list())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("transaction has ended");
    }

    @TestTemplate
    public void aRepeatableReadTransactionDoesNotSeeRowsCommittedMeanwhile(TestDatabase testDb) {
        var db = recorded(testDb);
        var seen = db.transaction(Isolation.REPEATABLE_READ, tx -> {
            var first = tx.from(Item.class).list().size();
            // another connection commits a new row while this transaction is open
            execute(testDb, "INSERT INTO Item (id, name) VALUES (99, 'late')");
            return first + ":" + tx.from(Item.class).list().size();
        });
        assertThat(seen).isEqualTo("2:2");
        // and once the transaction is over, the row is there
        assertThat(db.from(Item.class).list()).hasSize(3);
    }

    @TestTemplate
    public void aSwallowedNestedFailureRollsTheTransactionBackInsteadOfCommitting(TestDatabase testDb) {
        var db = recorded(testDb);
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

    @TestTemplate
    public void queriesAfterASwallowedNestedFailureAreRefused(TestDatabase testDb) {
        var db = recorded(testDb);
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

    @TestTemplate
    public void aNestedFailureThatPropagatesIsRethrownUnchanged(TestDatabase testDb) {
        var db = recorded(testDb);
        db.from(Item.class).list();
        reset();
        var cause = new IllegalArgumentException("nested boom");
        assertThatThrownBy(() -> db.transaction(tx -> tx.transaction(inner -> {
            throw cause;
        }))).isSameAs(cause);
        assertThat(calls).containsExactly("autoCommit=false", "rollback", "autoCommit=true", "close");
    }
}
