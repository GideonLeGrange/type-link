package decoding;

import org.junit.jupiter.api.Test;

import java.util.List;

import static me.legrange.typelink.Selects.sum;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Arithmetic is written with the brackets SQL needs to group it the way Java did. Without them {@code (a - b) / c}
 * came out as {@code a - b / c}, which SQL reads as {@code a - (b / c)}. A bracket goes around a left operand that
 * binds more loosely than its operator, and around a right operand that binds as loosely or more loosely; no others,
 * so plain expressions read as before. The same holds wherever arithmetic can appear.
 */
class Test_5110_ArithmeticGrouping {

    record Calc(long id, long a, long b, long c) {
    }

    private static String projection(CapturingDatabase db) {
        var sql = db.sql();
        return sql.substring("SELECT ".length(), sql.indexOf(" FROM "));
    }

    private static String select(java.util.function.Consumer<CapturingDatabase> query) {
        var db = new CapturingDatabase();
        query.accept(db);
        return projection(db);
    }

    @Test
    void aDifferenceDividedKeepsItsBrackets() {
        assertEquals("(Calc.a - Calc.b) / Calc.c", select(db -> db.from(Calc.class).list(r -> (r.a() - r.b()) / r.c())));
    }

    @Test
    void aSubtractionOnTheRightKeepsItsBrackets() {
        assertEquals("Calc.a - (Calc.b - Calc.c)", select(db -> db.from(Calc.class).list(r -> r.a() - (r.b() - r.c()))));
    }

    @Test
    void aChainOfSubtractionsNeedsNone() {
        assertEquals("Calc.a - Calc.b - Calc.c", select(db -> db.from(Calc.class).list(r -> r.a() - r.b() - r.c())));
    }

    @Test
    void aSumMultipliedKeepsItsBrackets() {
        assertEquals("(Calc.a + Calc.b) * Calc.c", select(db -> db.from(Calc.class).list(r -> (r.a() + r.b()) * r.c())));
    }

    @Test
    void aProductPlusNeedsNone() {
        assertEquals("Calc.a * Calc.b + Calc.c", select(db -> db.from(Calc.class).list(r -> r.a() * r.b() + r.c())));
    }

    @Test
    void aProductOnTheRightOfADivisionKeepsItsBrackets() {
        assertEquals("Calc.a / (Calc.b * Calc.c)", select(db -> db.from(Calc.class).list(r -> r.a() / (r.b() * r.c()))));
    }

    @Test
    void aDivisionOnTheRightOfAProductKeepsItsBrackets() {
        // a * b / c and a * (b / c) differ under integer division
        assertEquals("Calc.a * (Calc.b / Calc.c)", select(db -> db.from(Calc.class).list(r -> r.a() * (r.b() / r.c()))));
        assertEquals("Calc.a * Calc.b / Calc.c", select(db -> db.from(Calc.class).list(r -> r.a() * r.b() / r.c())));
    }

    @Test
    void aNegatedDifferenceKeepsItsBrackets() {
        assertEquals("? * (Calc.a - Calc.b)", select(db -> db.from(Calc.class).list(r -> -(r.a() - r.b()))));
    }

    @Test
    void capturedOperandsAreBoundAndBracketedTheSame() {
        var db = new CapturingDatabase();
        long from = 1000;
        long bucket = 300;
        db.from(Calc.class).list(r -> (r.a() - from) / bucket);

        assertEquals("(Calc.a - ?) / ?", projection(db));
        assertEquals(List.of(1000L, 300L), db.params());
    }

    @Test
    void inAPredicate() {
        var db = new CapturingDatabase();
        db.from(Calc.class).where(r -> (r.a() - r.b()) / r.c() > 2L).list();
        assertTrue(db.sql().endsWith(" WHERE (Calc.a - Calc.b) / Calc.c > ?"), db.sql());
    }

    @Test
    void inAGroupingAndAnAggregate() {
        var db = new CapturingDatabase();
        db.from(Calc.class).groupBy(r -> (r.a() - r.b()) / r.c()).list(r -> (r.a() - r.b()) / r.c(), r -> sum((r.a() + r.b()) * r.c()));
        assertEquals("SELECT (Calc.a - Calc.b) / Calc.c, SUM((Calc.a + Calc.b) * Calc.c) FROM Calc GROUP BY (Calc.a - Calc.b) / Calc.c",
                db.sql());
    }

    /**
     * PostgreSQL compares a grouped expression with the selected one including the numbers of their parameters, so
     * {@code a / $1} in the select list is not {@code a / $2} in the {@code GROUP BY}. A selected expression that is
     * also grouped by and holds a bound value is named instead, and the ordering uses the name too.
     */
    @Test
    void aGroupingWithBoundValuesNamesTheSelectColumn() {
        var db = new CapturingDatabase();
        long bucket = 10;
        db.from(Calc.class).groupBy(r -> r.a() / bucket).orderBy(r -> r.a() / bucket).list(r -> r.a() / bucket, r -> sum(r.b()));
        assertEquals("SELECT Calc.a / ? AS tl_1, SUM(Calc.b) FROM Calc GROUP BY tl_1 ORDER BY tl_1", db.sql());
        assertEquals(List.of(10L), db.params());
    }

    @Test
    void inAHaving() {
        var db = new CapturingDatabase();
        db.from(Calc.class).groupBy(Calc::a).having(r -> sum(r.b()) - (sum(r.c()) - 1L) > 0L).list(Calc::a);
        assertTrue(db.sql().endsWith(" HAVING SUM(Calc.b) - (SUM(Calc.c) - ?) > ?"), db.sql());
    }

    @Test
    void inAnOrdering() {
        var db = new CapturingDatabase();
        db.from(Calc.class).orderBy(r -> r.a() - (r.b() - r.c())).list();
        assertTrue(db.sql().endsWith(" ORDER BY Calc.a - (Calc.b - Calc.c)"), db.sql());
    }

    @Test
    void inAnUpdate() {
        var db = new CapturingDatabase();
        db.from(Calc.class).where(r -> r.id() == 1L).setExpr(Calc::a, r -> (r.a() - r.b()) / r.c()).update();
        assertEquals("UPDATE Calc SET a = (Calc.a - Calc.b) / Calc.c WHERE Calc.id = ?", db.updateSql());
    }
}
