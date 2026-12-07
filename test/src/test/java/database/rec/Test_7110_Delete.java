package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import me.legrange.typelink.QueryException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;

import java.util.List;

import static database.testing.WriteSupport.execute;
import static database.testing.WriteSupport.sql;
import static database.testing.WriteSupport.withoutAutoCommit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code delete()} and {@code deleteAll()}, on every database the suite runs on. The table is rebuilt before every
 * test, because deleting is the one thing the other test classes must never be exposed to.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7110_Delete extends DatabaseTest {

    public record Thing(Integer id, String name) {
    }

    @BeforeEach
    void rebuild(TestDatabase db) {
        execute(db,
                "DROP TABLE IF EXISTS Thing",
                "CREATE TABLE Thing (id INT, name VARCHAR(50))",
                "INSERT INTO Thing (id, name) VALUES (1, 'one'), (2, 'two'), (3, 'three'), (4, 'it''s')");
    }

    private static List<Integer> ids(TestDatabase db) {
        return sql(db).from(Thing.class).orderBy(Thing::id).list(Thing::id);
    }

    @TestTemplate
    public void deleteRemovesTheMatchingRowsAndCountsThem(TestDatabase db) {
        var deleted = sql(db).from(Thing.class).where(t -> t.id() > 2).delete();
        assertThat(deleted).isEqualTo(2);
        assertThat(ids(db)).containsExactly(1, 2);
    }

    @TestTemplate
    public void aDeleteThatMatchesNothingReturnsZero(TestDatabase db) {
        assertThat(sql(db).from(Thing.class).where(t -> t.id() > 100).delete()).isZero();
        assertThat(ids(db)).hasSize(4);
    }

    @TestTemplate
    public void capturedValuesAreBoundNotSpliced(TestDatabase db) {
        var name = "it's";
        assertThat(sql(db).from(Thing.class).where(t -> t.name().equals(name)).delete()).isOne();
        assertThat(ids(db)).containsExactly(1, 2, 3);
    }

    @TestTemplate
    public void inListsAndOrWork(TestDatabase db) {
        var doomed = List.of(1, 3);
        var deleted = sql(db).from(Thing.class).where(t -> doomed.contains(t.id())).or(t -> t.name().equals("two")).delete();
        assertThat(deleted).isEqualTo(3);
        assertThat(ids(db)).containsExactly(4);
    }

    @TestTemplate
    public void deleteAllEmptiesTheTable(TestDatabase db) {
        assertThat(sql(db).from(Thing.class).deleteAll()).isEqualTo(4);
        assertThat(ids(db)).isEmpty();
    }

    @TestTemplate
    public void aDeleteOutsideATransactionIsCommittedEvenWhenConnectionsArriveWithAutoCommitOff(TestDatabase db) {
        assertThat(withoutAutoCommit(db).from(Thing.class).where(t -> t.id() == 1).delete()).isOne();
        assertThat(ids(db)).containsExactly(2, 3, 4);
    }

    @TestTemplate
    public void aDeleteInsideATransactionIsRolledBackWithIt(TestDatabase db) {
        var database = sql(db);
        assertThatThrownBy(() -> database.transaction(tx -> {
            tx.from(Thing.class).where(t -> t.id() < 3).delete();
            assertThat(tx.from(Thing.class).list(Thing::id)).hasSize(2);
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(ids(db)).containsExactly(1, 2, 3, 4);
    }

    @TestTemplate
    public void aDeleteInsideATransactionIsCommittedWithIt(TestDatabase db) {
        var deleted = sql(db).transaction(tx -> tx.from(Thing.class).where(t -> t.id() < 3).delete());
        assertThat(deleted).isEqualTo(2);
        assertThat(ids(db)).containsExactly(3, 4);
    }

    @TestTemplate
    public void aFailingDeleteIsAQueryException(TestDatabase db) {
        execute(db, "DROP TABLE Thing");
        assertThatThrownBy(() -> sql(db).from(Thing.class).deleteAll()).isInstanceOf(QueryException.class);
    }
}
