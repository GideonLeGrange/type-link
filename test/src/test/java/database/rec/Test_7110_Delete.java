package database.rec;

import me.legrange.typelink.QueryException;
import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code delete()} and {@code deleteAll()} against H2. The table is rebuilt before every test, because deleting is
 * the one thing the other test classes must never be exposed to.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7110_Delete {

    private static final String URL = "jdbc:h2:mem:delete;DB_CLOSE_DELAY=-1";

    public record Thing(Integer id, String name) {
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
            st.execute("DROP TABLE IF EXISTS Thing");
            st.execute("CREATE TABLE Thing (id INT, name VARCHAR(50))");
            st.execute("INSERT INTO Thing (id, name) VALUES (1, 'one'), (2, 'two'), (3, 'three'), (4, 'it''s')");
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

    private static List<Integer> ids() {
        return db.from(Thing.class).orderBy(Thing::id).list(Thing::id);
    }

    @Test
    public void deleteRemovesTheMatchingRowsAndCountsThem() {
        var deleted = db.from(Thing.class).where(t -> t.id() > 2).delete();
        assertThat(deleted).isEqualTo(2);
        assertThat(ids()).containsExactly(1, 2);
    }

    @Test
    public void aDeleteThatMatchesNothingReturnsZero() {
        assertThat(db.from(Thing.class).where(t -> t.id() > 100).delete()).isZero();
        assertThat(ids()).hasSize(4);
    }

    @Test
    public void capturedValuesAreBoundNotSpliced() {
        var name = "it's";
        assertThat(db.from(Thing.class).where(t -> t.name().equals(name)).delete()).isOne();
        assertThat(ids()).containsExactly(1, 2, 3);
    }

    @Test
    public void inListsAndOrWork() {
        var doomed = List.of(1, 3);
        var deleted = db.from(Thing.class).where(t -> doomed.contains(t.id())).or(t -> t.name().equals("two")).delete();
        assertThat(deleted).isEqualTo(3);
        assertThat(ids()).containsExactly(4);
    }

    @Test
    public void deleteAllEmptiesTheTable() {
        assertThat(db.from(Thing.class).deleteAll()).isEqualTo(4);
        assertThat(ids()).isEmpty();
    }

    @Test
    public void aDeleteOutsideATransactionIsCommittedEvenWhenConnectionsArriveWithAutoCommitOff() {
        var manual = new SqlDatabase<>(() -> connect(false), TableMapper.RECORD_MAPPER);
        assertThat(manual.from(Thing.class).where(t -> t.id() == 1).delete()).isOne();
        assertThat(ids()).containsExactly(2, 3, 4);
    }

    @Test
    public void aDeleteInsideATransactionIsRolledBackWithIt() {
        assertThatThrownBy(() -> db.transaction(tx -> {
            tx.from(Thing.class).where(t -> t.id() < 3).delete();
            assertThat(tx.from(Thing.class).list(Thing::id)).hasSize(2);
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(ids()).containsExactly(1, 2, 3, 4);
    }

    @Test
    public void aDeleteInsideATransactionIsCommittedWithIt() {
        var deleted = db.transaction(tx -> tx.from(Thing.class).where(t -> t.id() < 3).delete());
        assertThat(deleted).isEqualTo(2);
        assertThat(ids()).containsExactly(3, 4);
    }

    @Test
    public void aFailingDeleteIsAQueryException() {
        var broken = new SqlDatabase<>(() -> connect(true), TableMapper.RECORD_MAPPER);
        try (var st = keepAlive.createStatement()) {
            st.execute("DROP TABLE Thing");
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
        assertThatThrownBy(() -> broken.from(Thing.class).deleteAll()).isInstanceOf(QueryException.class);
    }
}
