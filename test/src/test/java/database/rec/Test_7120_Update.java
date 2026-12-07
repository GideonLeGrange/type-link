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
 * {@code set}/{@code setExpr}/{@code update()}, on every database the suite runs on. The table is rebuilt before every
 * test.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7120_Update extends DatabaseTest {

    public record Gadget(Integer id, String name, Integer stock) {
    }

    @BeforeEach
    void rebuild(TestDatabase db) {
        execute(db,
                "DROP TABLE IF EXISTS Gadget",
                "CREATE TABLE Gadget (id INT, name VARCHAR(50), stock INT)",
                "INSERT INTO Gadget (id, name, stock) VALUES (1, 'one', 10), (2, 'two', 20), (3, 'three', NULL)");
    }

    private static List<Gadget> all(TestDatabase db) {
        return sql(db).from(Gadget.class).orderBy(Gadget::id).list();
    }

    @TestTemplate
    public void setChangesTheMatchingRowsAndCountsThem(TestDatabase db) {
        var changed = sql(db).from(Gadget.class).where(g -> g.id() > 1).set(Gadget::name, "renamed").update();
        assertThat(changed).isEqualTo(2);
        assertThat(all(db)).containsExactly(
                new Gadget(1, "one", 10), new Gadget(2, "renamed", 20), new Gadget(3, "renamed", null));
    }

    @TestTemplate
    public void severalAssignmentsAreAppliedTogether(TestDatabase db) {
        sql(db).from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "uno").set(Gadget::stock, 99).update();
        assertThat(all(db).getFirst()).isEqualTo(new Gadget(1, "uno", 99));
    }

    @TestTemplate
    public void anExpressionReadsTheRowsOwnOldValue(TestDatabase db) {
        sql(db).from(Gadget.class).where(g -> g.stock() != null).setExpr(Gadget::stock, g -> g.stock() + 5).update();
        assertThat(all(db)).extracting(Gadget::stock).containsExactly(15, 25, null);
    }

    @TestTemplate
    public void aStringExpressionConcatenates(TestDatabase db) {
        sql(db).from(Gadget.class).where(g -> g.id() == 2).setExpr(Gadget::name, g -> g.name() + "!").update();
        assertThat(all(db).get(1).name()).isEqualTo("two!");
    }

    @TestTemplate
    public void aNullValueSetsTheColumnToNull(TestDatabase db) {
        sql(db).from(Gadget.class).where(g -> g.id() == 1).set(Gadget::stock, null).update();
        assertThat(all(db).getFirst().stock()).isNull();
    }

    @TestTemplate
    public void aValueWithAQuoteIsBoundNotSpliced(TestDatabase db) {
        sql(db).from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "it's'; DROP TABLE Gadget; --").update();
        assertThat(all(db).getFirst().name()).isEqualTo("it's'; DROP TABLE Gadget; --");
    }

    @TestTemplate
    public void setAllChangesEveryRow(TestDatabase db) {
        assertThat(sql(db).from(Gadget.class).setAll(Gadget::name, "same").update()).isEqualTo(3);
        assertThat(all(db)).extracting(Gadget::name).containsOnly("same");
    }

    @TestTemplate
    public void anUpdateThatMatchesNothingReturnsZero(TestDatabase db) {
        assertThat(sql(db).from(Gadget.class).where(g -> g.id() > 100).set(Gadget::name, "x").update()).isZero();
    }

    @TestTemplate
    public void anUpdateOutsideATransactionIsCommittedEvenWhenConnectionsArriveWithAutoCommitOff(TestDatabase db) {
        withoutAutoCommit(db).from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "kept").update();
        assertThat(all(db).getFirst().name()).isEqualTo("kept");
    }

    @TestTemplate
    public void anUpdateInsideATransactionIsRolledBackWithIt(TestDatabase db) {
        var database = sql(db);
        assertThatThrownBy(() -> database.transaction(tx -> {
            tx.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "gone").update();
            assertThat(tx.from(Gadget.class).where(g -> g.id() == 1).list().getFirst().name()).isEqualTo("gone");
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(all(db).getFirst().name()).isEqualTo("one");
    }

    @TestTemplate
    public void updatesAndDeletesShareATransaction(TestDatabase db) {
        sql(db).transaction(tx -> {
            tx.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::stock, 0).update();
            tx.from(Gadget.class).where(g -> g.id() == 3).delete();
            return null;
        });
        assertThat(all(db)).containsExactly(new Gadget(1, "one", 0), new Gadget(2, "two", 20));
    }

    @TestTemplate
    public void aFailingUpdateIsAQueryException(TestDatabase db) {
        execute(db, "DROP TABLE Gadget");
        assertThatThrownBy(() -> sql(db).from(Gadget.class).setAll(Gadget::name, "x").update()).isInstanceOf(QueryException.class);
    }
}
