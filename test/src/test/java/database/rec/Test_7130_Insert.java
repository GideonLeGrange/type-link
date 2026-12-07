package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import me.legrange.typelink.BeanMapper;
import me.legrange.typelink.QueryException;
import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;

import java.sql.SQLException;
import java.util.List;

import static database.testing.WriteSupport.autoKey;
import static database.testing.WriteSupport.execute;
import static database.testing.WriteSupport.sql;
import static database.testing.WriteSupport.withoutAutoCommit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code insert}, {@code insertAll} and {@code insertGenerating}, on every database the suite runs on. The tables are
 * rebuilt before every test; their key column is the one piece of DDL that differs between databases.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7130_Insert extends DatabaseTest {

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

    @BeforeEach
    void rebuild(TestDatabase db) {
        execute(db,
                "DROP TABLE IF EXISTS Part",
                "CREATE TABLE Part (" + autoKey(db) + ", name VARCHAR(100), qty INT, kind VARCHAR(10))",
                "DROP TABLE IF EXISTS Bolt",
                "CREATE TABLE Bolt (" + autoKey(db) + ", name VARCHAR(100))");
    }

    private static List<Part> parts(TestDatabase db) {
        return sql(db).from(Part.class).orderBy(Part::id).list();
    }

    @TestTemplate
    public void insertWritesTheRowAndReturnsOne(TestDatabase db) {
        assertThat(sql(db).insert(new Part(10, "gear", 5, Kind.LARGE))).isOne();
        assertThat(parts(db)).containsExactly(new Part(10, "gear", 5, Kind.LARGE));
    }

    @TestTemplate
    public void aNullIsWrittenAsNull(TestDatabase db) {
        sql(db).insert(new Part(1, "gear", null, Kind.SMALL));
        assertThat(parts(db).getFirst().qty()).isNull();
    }

    @TestTemplate
    public void aValueWithAQuoteIsBoundNotSpliced(TestDatabase db) {
        var name = "it's'; DROP TABLE Part; --";
        sql(db).insert(new Part(1, name, 1, Kind.SMALL));
        assertThat(parts(db).getFirst().name()).isEqualTo(name);
    }

    @TestTemplate
    public void insertAllWritesEveryRowInOneBatch(TestDatabase db) {
        var count = sql(db).insertAll(List.of(new Part(1, "a", 1, Kind.SMALL), new Part(2, "b", 2, Kind.LARGE), new Part(3, "c", 3, Kind.SMALL)));
        assertThat(count).isEqualTo(3);
        assertThat(parts(db)).extracting(Part::name).containsExactly("a", "b", "c");
    }

    @TestTemplate
    public void anEmptyBatchInsertsNothing(TestDatabase db) {
        assertThat(sql(db).insertAll(List.<Part>of())).isZero();
        assertThat(parts(db)).isEmpty();
    }

    @TestTemplate
    public void aBatchIsAllOrNothing(TestDatabase db) {
        assertThatThrownBy(() -> sql(db).insertAll(List.of(new Part(1, "a", 1, Kind.SMALL), new Part(1, "dup", 2, Kind.LARGE))))
                .isInstanceOf(QueryException.class);
        assertThat(parts(db)).isEmpty();
    }

    @TestTemplate
    public void insertGeneratingReturnsTheRowWithTheKeyTheDatabaseChose(TestDatabase db) {
        var first = sql(db).insertGenerating(new Part(null, "gear", 5, Kind.LARGE), Part::id);
        var second = sql(db).insertGenerating(new Part(null, "cog", null, Kind.SMALL), Part::id);

        assertThat(first.id()).isNotNull();
        assertThat(second.id()).isGreaterThan(first.id());
        assertThat(first).isEqualTo(new Part(first.id(), "gear", 5, Kind.LARGE));
        assertThat(parts(db)).containsExactly(first, second);
    }

    @TestTemplate
    public void theValueGivenForAGeneratedColumnIsIgnored(TestDatabase db) {
        var saved = sql(db).insertGenerating(new Part(999, "gear", 1, Kind.SMALL), Part::id);
        assertThat(saved.id()).isNotEqualTo(999);
    }

    @TestTemplate
    public void anInsertOutsideATransactionIsCommittedEvenWhenConnectionsArriveWithAutoCommitOff(TestDatabase db) {
        var manual = withoutAutoCommit(db);
        manual.insert(new Part(1001, "kept", 1, Kind.SMALL));
        manual.insertGenerating(new Part(null, "kept too", 1, Kind.SMALL), Part::id);
        assertThat(parts(db)).extracting(Part::name).containsExactlyInAnyOrder("kept", "kept too");
    }

    @TestTemplate
    public void anInsertInsideATransactionIsRolledBackWithIt(TestDatabase db) {
        assertThatThrownBy(() -> sql(db).transaction(tx -> {
            tx.insert(new Part(1001, "gone", 1, Kind.SMALL));
            var saved = tx.insertGenerating(new Part(null, "gone too", 1, Kind.SMALL), Part::id);
            assertThat(tx.from(Part.class).list()).hasSize(2).contains(saved);
            throw new IllegalStateException("abort");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(parts(db)).isEmpty();
    }

    @TestTemplate
    public void insertsUpdatesAndDeletesShareATransaction(TestDatabase db) {
        sql(db).transaction(tx -> {
            var saved = tx.insertGenerating(new Part(null, "gear", 1, Kind.SMALL), Part::id);
            tx.insert(new Part(1050, "cog", 1, Kind.SMALL));
            tx.from(Part.class).where(p -> p.id() == saved.id()).set(Part::qty, 9).update();
            tx.from(Part.class).where(p -> p.id() == 1050).delete();
            return null;
        });
        assertThat(parts(db)).singleElement().satisfies(p -> {
            assertThat(p.name()).isEqualTo("gear");
            assertThat(p.qty()).isEqualTo(9);
        });
    }

    @TestTemplate
    public void aBeanIsInsertedThroughTheBeanMapper(TestDatabase db) {
        var beans = new SqlDatabase<Base>(() -> {
            try {
                return db.getConnection();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }, new BeanMapper<>(Base.class));
        var bolt = new Bolt();
        bolt.setName("hex");
        var saved = beans.insertGenerating(bolt, Bolt::getId);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getName()).isEqualTo("hex");
        assertThat(beans.from(Bolt.class).list()).singleElement().extracting(Bolt::getName).isEqualTo("hex");
    }

    @TestTemplate
    public void aMapperThatCannotReadObjectsSaysSo(TestDatabase db) {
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
        var old = new SqlDatabase<>(() -> {
            try {
                return db.getConnection();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }, mapper);
        assertThatThrownBy(() -> old.insert(new Part(1, "x", 1, Kind.SMALL)))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("cannot read column values");
    }
}
