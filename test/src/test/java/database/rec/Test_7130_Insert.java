package database.rec;

import me.legrange.typelink.BeanMapper;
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
 * {@code insert}, {@code insertAll} and {@code insertGenerating} against H2. The table is rebuilt before every test.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7130_Insert {

    private static final String URL = "jdbc:h2:mem:insert;DB_CLOSE_DELAY=-1";

    public enum Kind {SMALL, LARGE}

    public record Part(Integer id, String name, Integer qty, Kind kind) {
    }

    public static class Base {
    }

    public static class Bolt extends Base {
        private Integer id;
        private String name;

        public Integer getId() {
            return id;
        }

        public void setId(Integer id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }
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
            st.execute("DROP TABLE IF EXISTS Part");
            st.execute("CREATE TABLE Part (id INT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100), qty INT, kind VARCHAR(10))");
            st.execute("DROP TABLE IF EXISTS Bolt");
            st.execute("CREATE TABLE Bolt (id INT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100))");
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

    private static List<Part> parts() {
        return db.from(Part.class).orderBy(Part::id).list();
    }

    @Test
    public void insertWritesTheRowAndReturnsOne() {
        assertThat(db.insert(new Part(10, "gear", 5, Kind.LARGE))).isOne();
        assertThat(parts()).containsExactly(new Part(10, "gear", 5, Kind.LARGE));
    }

    @Test
    public void aNullIsWrittenAsNull() {
        db.insert(new Part(1, "gear", null, Kind.SMALL));
        assertThat(parts().getFirst().qty()).isNull();
    }

    @Test
    public void aValueWithAQuoteIsBoundNotSpliced() {
        var name = "it's'; DROP TABLE Part; --";
        db.insert(new Part(1, name, 1, Kind.SMALL));
        assertThat(parts().getFirst().name()).isEqualTo(name);
    }

    @Test
    public void insertAllWritesEveryRowInOneBatch() {
        var count = db.insertAll(List.of(new Part(1, "a", 1, Kind.SMALL), new Part(2, "b", 2, Kind.LARGE), new Part(3, "c", 3, Kind.SMALL)));
        assertThat(count).isEqualTo(3);
        assertThat(parts()).extracting(Part::name).containsExactly("a", "b", "c");
    }

    @Test
    public void anEmptyBatchInsertsNothing() {
        assertThat(db.insertAll(List.<Part>of())).isZero();
        assertThat(parts()).isEmpty();
    }

    @Test
    public void aBatchIsAllOrNothing() {
        assertThatThrownBy(() -> db.insertAll(List.of(new Part(1, "a", 1, Kind.SMALL), new Part(1, "dup", 2, Kind.LARGE))))
                .isInstanceOf(QueryException.class);
        assertThat(parts()).isEmpty();
    }

    @Test
    public void insertGeneratingReturnsTheRowWithTheKeyTheDatabaseChose() {
        var first = db.insertGenerating(new Part(null, "gear", 5, Kind.LARGE), Part::id);
        var second = db.insertGenerating(new Part(null, "cog", null, Kind.SMALL), Part::id);

        assertThat(first.id()).isNotNull();
        assertThat(second.id()).isGreaterThan(first.id());
        assertThat(first).isEqualTo(new Part(first.id(), "gear", 5, Kind.LARGE));
        assertThat(parts()).containsExactly(first, second);
    }

    @Test
    public void theValueGivenForAGeneratedColumnIsIgnored() {
        var saved = db.insertGenerating(new Part(999, "gear", 1, Kind.SMALL), Part::id);
        assertThat(saved.id()).isNotEqualTo(999);
    }

    @Test
    public void anInsertOutsideATransactionIsCommittedEvenWhenConnectionsArriveWithAutoCommitOff() {
        var manual = new SqlDatabase<>(() -> connect(false), TableMapper.RECORD_MAPPER);
        manual.insert(new Part(1001, "kept", 1, Kind.SMALL));
        manual.insertGenerating(new Part(null, "kept too", 1, Kind.SMALL), Part::id);
        assertThat(parts()).extracting(Part::name).containsExactlyInAnyOrder("kept", "kept too");
    }

    @Test
    public void anInsertInsideATransactionIsRolledBackWithIt() {
        assertThatThrownBy(() -> db.transaction(tx -> {
            tx.insert(new Part(1001, "gone", 1, Kind.SMALL));
            var saved = tx.insertGenerating(new Part(null, "gone too", 1, Kind.SMALL), Part::id);
            assertThat(tx.from(Part.class).list()).hasSize(2).contains(saved);
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(parts()).isEmpty();
    }

    @Test
    public void insertsUpdatesAndDeletesShareATransaction() {
        db.transaction(tx -> {
            var saved = tx.insertGenerating(new Part(null, "gear", 1, Kind.SMALL), Part::id);
            tx.insert(new Part(1050, "cog", 1, Kind.SMALL));
            tx.from(Part.class).where(p -> p.id() == saved.id()).set(Part::qty, 9).update();
            tx.from(Part.class).where(p -> p.id() == 1050).delete();
            return null;
        });
        assertThat(parts()).singleElement().satisfies(p -> {
            assertThat(p.name()).isEqualTo("gear");
            assertThat(p.qty()).isEqualTo(9);
        });
    }

    @Test
    public void aBeanIsInsertedThroughTheBeanMapper() {
        var beans = new SqlDatabase<Base>(() -> connect(true), new BeanMapper<>(Base.class));
        var bolt = new Bolt();
        bolt.setName("hex");
        var saved = beans.insertGenerating(bolt, Bolt::getId);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getName()).isEqualTo("hex");
        assertThat(beans.from(Bolt.class).list()).singleElement().extracting(Bolt::getName).isEqualTo("hex");
    }

    @Test
    public void aMapperThatCannotReadObjectsSaysSo() {
        var mapper = new TableMapper<Record>() {
            private final TableMapper<Record> real = TableMapper.RECORD_MAPPER;

            public boolean isTable(Class<? extends Record> type) {
                return real.isTable(type);
            }

            public String tableName(Class<? extends Record> type) {
                return real.tableName(type);
            }

            public boolean isColumn(java.lang.reflect.Method method) {
                return real.isColumn(method);
            }

            public boolean isColumn(java.lang.reflect.Field field) {
                return real.isColumn(field);
            }

            public String columnName(java.lang.reflect.Method method) {
                return real.columnName(method);
            }

            public String columnName(java.lang.reflect.Field field) {
                return real.columnName(field);
            }

            public List<String> columnNames(Class<? extends Record> type) {
                return real.columnNames(type);
            }

            public Class<?> columnType(Class<? extends Record> type, String name) {
                return real.columnType(type, name);
            }

            public Object assemble(Class<? extends Record> type, java.util.Map<String, Object> values) {
                return real.assemble(type, values);
            }
        };
        var old = new SqlDatabase<>(() -> connect(true), mapper);
        assertThatThrownBy(() -> old.insert(new Part(1, "x", 1, Kind.SMALL)))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("cannot read column values");
    }
}
