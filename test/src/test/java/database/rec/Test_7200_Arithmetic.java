package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import me.legrange.typelink.Row4;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

import static database.testing.WriteSupport.execute;
import static database.testing.WriteSupport.sql;
import static me.legrange.typelink.Selects.count;
import static me.legrange.typelink.Selects.max;
import static me.legrange.typelink.Selects.min;
import static me.legrange.typelink.Selects.sum;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Arithmetic gives on the database what the same expression gives in Java: grouped as Java grouped it (the generated
 * SQL once lost its brackets), and with {@code int} and {@code long} division and {@code %} truncating toward zero (SQL's
 * {@code /} is a decimal division on MariaDB). The values are chosen so that a wrong grouping or a decimal division
 * gives a different answer. Every expected value is computed in Java over the same rows.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7200_Arithmetic extends DatabaseTest {

    public record Calc(Integer id, Long a, Long b, Long c, Integer n, Integer m) {
    }

    @BeforeEach
    void rebuild(TestDatabase db) {
        execute(db,
                "DROP TABLE IF EXISTS Calc",
                "CREATE TABLE Calc (id INT, a BIGINT, b BIGINT, c BIGINT, n INT, m INT)",
                "INSERT INTO Calc (id, a, b, c, n, m) VALUES "
                        + "(1, 100, 20, 4, 7, 2), (2, 7, 2, 3, -7, 2), (3, -50, 13, 6, 9, 4), (4, 61, 17, 5, -9, 4)");
    }

    private static List<Calc> rows(TestDatabase db) {
        return sql(db).from(Calc.class).orderBy(Calc::id).list();
    }

    private static List<Long> expected(TestDatabase db, ToLongFunction<Calc> function) {
        return rows(db).stream().map(function::applyAsLong).toList();
    }

    @TestTemplate
    public void aDifferenceDivided(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> (r.a() - r.b()) / r.c()))
                .isEqualTo(expected(db, r -> (r.a() - r.b()) / r.c()));
    }

    @TestTemplate
    public void aSubtractionOnTheRight(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.a() - (r.b() - r.c())))
                .isEqualTo(expected(db, r -> r.a() - (r.b() - r.c())));
    }

    @TestTemplate
    public void aChainOfSubtractions(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.a() - r.b() - r.c()))
                .isEqualTo(expected(db, r -> r.a() - r.b() - r.c()));
    }

    @TestTemplate
    public void aSumMultiplied(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> (r.a() + r.b()) * r.c()))
                .isEqualTo(expected(db, r -> (r.a() + r.b()) * r.c()));
    }

    @TestTemplate
    public void aProductPlus(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.a() * r.b() + r.c()))
                .isEqualTo(expected(db, r -> r.a() * r.b() + r.c()));
    }

    @TestTemplate
    public void aDivisionByAProduct(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.a() / (r.b() * r.c())))
                .isEqualTo(expected(db, r -> r.a() / (r.b() * r.c())));
    }

    @TestTemplate
    public void aProductOfADivision(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.a() * (r.b() / r.c())))
                .isEqualTo(expected(db, r -> r.a() * (r.b() / r.c())));
    }

    @TestTemplate
    public void aCapturedOperand(TestDatabase db) {
        long from = 36;
        long bucket = 7;
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> (r.a() - from) / bucket))
                .isEqualTo(expected(db, r -> (r.a() - from) / bucket));
    }

    @TestTemplate
    public void intDivisionTruncatesTowardZero(TestDatabase db) {
        // 7 / 2 = 3 and -7 / 2 = -3 in Java; MariaDB's "/" gives 3.5000 and -3.5000
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.n() / r.m()))
                .isEqualTo(rows(db).stream().map(r -> r.n() / r.m()).toList())
                .startsWith(3, -3);
    }

    @TestTemplate
    public void aLongColumnDividedByACapturedLong(TestDatabase db) {
        long divisor = 3;
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.a() / divisor))
                .isEqualTo(expected(db, r -> r.a() / divisor));
    }

    @TestTemplate
    public void anIntegerDivisionInAPredicate(TestDatabase db) {
        // the decimal 3.5 is not 3, so on MariaDB this once matched nothing
        assertThat(sql(db).from(Calc.class).where(r -> r.n() / r.m() == 3).list(Calc::id)).containsExactly(1);
    }

    @TestTemplate
    public void moduloKeepsTheSignOfTheDividend(TestDatabase db) {
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.n() % r.m()))
                .isEqualTo(rows(db).stream().map(r -> r.n() % r.m()).toList());
        assertThat(sql(db).from(Calc.class).orderBy(Calc::id).list(r -> r.a() % 7L))
                .isEqualTo(expected(db, r -> r.a() % 7L));
    }

    @TestTemplate
    public void anUpdateComputesAsJavaDoes(TestDatabase db) {
        var want = expected(db, r -> (r.a() - r.b()) / r.c());
        sql(db).from(Calc.class).setAllExpr(Calc::a, r -> (r.a() - r.b()) / r.c()).update();
        assertThat(rows(db)).extracting(Calc::a).isEqualTo(want);
    }

    /** A computed group key with three aggregates: four columns from one table. */
    @TestTemplate
    public void aGroupedFourColumnProjection(TestDatabase db) {
        long bucket = 2;
        var got = sql(db).from(Calc.class)
                .groupBy(r -> r.m() / bucket)
                .orderBy(r -> r.m() / bucket)
                .list(r -> r.m() / bucket, r -> min(r.a()), r -> max(r.b() - r.c()), r -> count(r));

        Map<Long, List<Calc>> groups = rows(db).stream()
                .collect(Collectors.groupingBy(r -> r.m() / bucket, TreeMap::new, Collectors.toList()));
        var want = groups.entrySet().stream()
                .map(e -> List.<Object>of(e.getKey(),
                        e.getValue().stream().map(Calc::a).min(Comparator.naturalOrder()).orElseThrow(),
                        e.getValue().stream().map(r -> r.b() - r.c()).max(Comparator.naturalOrder()).orElseThrow(),
                        (long) e.getValue().size()))
                .toList();
        assertThat(got.stream().map(Test_7200_Arithmetic::values).toList()).isEqualTo(want);
    }

    static List<Object> values(Row4<?, ?, ?, ?> row) {
        return List.of(row.v1(), row.v2(), row.v3(), row.v4());
    }

    @TestTemplate
    public void anAggregateOfFourColumns(TestDatabase db) {
        var got = sql(db).from(Calc.class).aggregate(r -> sum(r.a()), r -> min(r.b()), r -> max(r.c()), r -> count(r));
        var rows = rows(db);
        assertThat(values(got)).isEqualTo(List.<Object>of(
                rows.stream().mapToLong(Calc::a).sum(),
                rows.stream().mapToLong(Calc::b).min().orElseThrow(),
                rows.stream().mapToLong(Calc::c).max().orElseThrow(),
                (long) rows.size()));
    }

    @TestTemplate
    public void minAndMaxTakeALambda(TestDatabase db) {
        var got = sql(db).from(Calc.class).aggregate(min(r -> r.a()), max(r -> r.a()));
        var rows = rows(db);
        assertThat(got.v1()).isEqualTo(rows.stream().mapToLong(Calc::a).min().orElseThrow());
        assertThat(got.v2()).isEqualTo(rows.stream().mapToLong(Calc::a).max().orElseThrow());
    }
}
