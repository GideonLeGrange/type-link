package database.rec;

import me.legrange.typelink.QueryException;
import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code set}/{@code setExpr}/{@code update()} against H2. The table is rebuilt before every test.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7120_Update {

    private static final String URL = "jdbc:h2:mem:update;DB_CLOSE_DELAY=-1";

    public record Gadget(Integer id, String name, Integer stock) {
    }

    private static Connection keepAlive;
    private static SqlDatabase<Record> db;

    @BeforeAll
    static void setUp() throws SQLException {
        keepAlive = DriverManager.getConnection(URL);
        db = new SqlDatabase<>(() -> connect(true), TableMapper.RECORD_MAPPER);
    }

    @AfterAll
    static void tearDown() throws SQLException {
        keepAlive.close();
    }

    @BeforeEach
    void rebuild() throws SQLException {
        try (var st = keepAlive.createStatement()) {
            st.execute("DROP TABLE IF EXISTS Gadget");
            st.execute("CREATE TABLE Gadget (id INT, name VARCHAR(50), stock INT)");
            st.execute("INSERT INTO Gadget (id, name, stock) VALUES (1, 'one', 10), (2, 'two', 20), (3, 'three', NULL)");
        }
    }

    private static Connection connect(boolean autoCommit) {
        try {
            var con = DriverManager.getConnection(URL);
            con.setAutoCommit(autoCommit);
            return con;
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private static List<Gadget> all() {
        return db.from(Gadget.class).orderBy(Gadget::id).list();
    }

    @Test
    public void setChangesTheMatchingRowsAndCountsThem() {
        var changed = db.from(Gadget.class).where(g -> g.id() > 1).set(Gadget::name, "renamed").update();
        assertThat(changed).isEqualTo(2);
        assertThat(all()).containsExactly(
                new Gadget(1, "one", 10), new Gadget(2, "renamed", 20), new Gadget(3, "renamed", null));
    }

    @Test
    public void severalAssignmentsAreAppliedTogether() {
        db.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "uno").set(Gadget::stock, 99).update();
        assertThat(all().getFirst()).isEqualTo(new Gadget(1, "uno", 99));
    }

    @Test
    public void anExpressionReadsTheRowsOwnOldValue() {
        db.from(Gadget.class).where(g -> g.stock() != null).setExpr(Gadget::stock, g -> g.stock() + 5).update();
        assertThat(all()).extracting(Gadget::stock).containsExactly(15, 25, null);
    }

    @Test
    public void aStringExpressionConcatenates() {
        db.from(Gadget.class).where(g -> g.id() == 2).setExpr(Gadget::name, g -> g.name() + "!").update();
        assertThat(all().get(1).name()).isEqualTo("two!");
    }

    @Test
    public void aNullValueSetsTheColumnToNull() {
        db.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::stock, null).update();
        assertThat(all().getFirst().stock()).isNull();
    }

    @Test
    public void aValueWithAQuoteIsBoundNotSpliced() {
        db.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "it's'; DROP TABLE Gadget; --").update();
        assertThat(all().getFirst().name()).isEqualTo("it's'; DROP TABLE Gadget; --");
    }

    @Test
    public void setAllChangesEveryRow() {
        assertThat(db.from(Gadget.class).setAll(Gadget::name, "same").update()).isEqualTo(3);
        assertThat(all()).extracting(Gadget::name).containsOnly("same");
    }

    @Test
    public void anUpdateThatMatchesNothingReturnsZero() {
        assertThat(db.from(Gadget.class).where(g -> g.id() > 100).set(Gadget::name, "x").update()).isZero();
    }

    @Test
    public void anUpdateOutsideATransactionIsCommittedEvenWhenConnectionsArriveWithAutoCommitOff() {
        var manual = new SqlDatabase<>(() -> connect(false), TableMapper.RECORD_MAPPER);
        manual.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "kept").update();
        assertThat(all().getFirst().name()).isEqualTo("kept");
    }

    @Test
    public void anUpdateInsideATransactionIsRolledBackWithIt() {
        assertThatThrownBy(() -> db.transaction(tx -> {
            tx.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::name, "gone").update();
            assertThat(tx.from(Gadget.class).where(g -> g.id() == 1).list().getFirst().name()).isEqualTo("gone");
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(all().getFirst().name()).isEqualTo("one");
    }

    @Test
    public void updatesAndDeletesShareATransaction() {
        db.transaction(tx -> {
            tx.from(Gadget.class).where(g -> g.id() == 1).set(Gadget::stock, 0).update();
            tx.from(Gadget.class).where(g -> g.id() == 3).delete();
            return null;
        });
        assertThat(all()).containsExactly(new Gadget(1, "one", 0), new Gadget(2, "two", 20));
    }

    @Test
    public void aFailingUpdateIsAQueryException() {
        try (var st = keepAlive.createStatement()) {
            st.execute("DROP TABLE Gadget");
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        assertThatThrownBy(() -> db.from(Gadget.class).setAll(Gadget::name, "x").update()).isInstanceOf(QueryException.class);
    }
}
