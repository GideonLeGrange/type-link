package decoding;

import me.legrange.typelink.sql.generator.Dialect;
import me.legrange.typelink.sql.generator.IdentifierQuoter;
import me.legrange.typelink.sql.generator.SqlGenerateException;
import me.legrange.typelink.sql.generator.SqlGenerator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code Instant.getEpochSecond()} and {@code toEpochMilli()} of a column become a {@code BIGINT} expression that the
 * dialect writes, so a time can take part in arithmetic: grouping rows into time buckets, say. The default dialect has
 * no portable way to write it and refuses. Of a captured {@code Instant} the count is taken in Java and bound.
 * The dialects' SQL is zone-free; the instant zone's offset is applied by the generator.
 */
class Test_5130_EpochTime {

    record Sample(long id, Instant time) {
    }

    private static String projection(CapturingDatabase db, Dialect dialect) {
        var sql = SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, dialect).sql();
        return sql.substring("SELECT ".length(), sql.lastIndexOf(" FROM Sample"));
    }

    @Test
    void epochSecondsPerDialect() {
        var db = new CapturingDatabase();
        db.from(Sample.class).list(s -> s.time().getEpochSecond());

        assertEquals("FLOOR(FLOOR(TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', Sample.time) / 1000) / 1000)", projection(db, Dialect.MARIADB));
        assertEquals("CAST(FLOOR(EXTRACT(EPOCH FROM Sample.time)) AS BIGINT)", projection(db, Dialect.POSTGRESQL));
        assertEquals("CAST(FLOOR(EXTRACT(EPOCH FROM Sample.time)) AS BIGINT)", projection(db, Dialect.H2));
    }

    @Test
    void epochMillisPerDialect() {
        var db = new CapturingDatabase();
        db.from(Sample.class).list(s -> s.time().toEpochMilli());

        assertEquals("FLOOR(TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', Sample.time) / 1000)", projection(db, Dialect.MARIADB));
        assertEquals("CAST(FLOOR(EXTRACT(EPOCH FROM Sample.time) * 1000) AS BIGINT)", projection(db, Dialect.POSTGRESQL));
    }

    @Test
    void theDefaultDialectRefusesAndNamesTheDialectsThatCan() {
        var db = new CapturingDatabase();
        db.from(Sample.class).list(s -> s.time().getEpochSecond());

        var e = assertThrows(SqlGenerateException.class, () -> SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.DEFAULT));
        assertTrue(e.getMessage().contains("Dialect.MARIADB"), e.getMessage());
    }

    @Test
    void anEpochCountTakesPartInArithmetic() {
        var db = new CapturingDatabase();
        long from = 1_700_000_000L;
        long bucket = 300;
        db.from(Sample.class).groupBy(s -> (s.time().getEpochSecond() - from) / bucket).list(s -> (s.time().getEpochSecond() - from) / bucket);

        var sql = SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.MARIADB);
        // grouped by the select column's alias: see Test_5110_ArithmeticGrouping.aGroupingWithBoundValuesNamesTheSelectColumn
        assertEquals("SELECT (FLOOR(FLOOR(TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', Sample.time) / 1000) / 1000) - ?) DIV ? AS tl_1 FROM Sample GROUP BY tl_1", sql.sql());
        assertEquals(List.of(from, bucket), sql.params());
    }

    @Test
    void inAPredicate() {
        var db = new CapturingDatabase();
        db.from(Sample.class).where(s -> s.time().getEpochSecond() > 100L).list();

        assertTrue(SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.POSTGRESQL).sql()
                .endsWith(" WHERE CAST(FLOOR(EXTRACT(EPOCH FROM Sample.time)) AS BIGINT) > ?"));
    }

    @Test
    void aCapturedInstantIsCountedInJava() {
        var db = new CapturingDatabase();
        var start = Instant.parse("2026-01-01T00:00:00.750Z");
        db.from(Sample.class).where(s -> s.id() > start.getEpochSecond()).list();

        assertTrue(db.sql().endsWith(" WHERE Sample.id > ?"), db.sql());
        assertEquals(List.of(start.getEpochSecond()), db.params());
    }

    record Window(Instant start) {
    }

    static final class Holder {
        final Instant start = Instant.parse("2026-02-01T00:00:00.500Z");
    }

    /** Any Instant that is not a column is still counted in Java and bound, as it was before 2.1. */
    @Test
    void anInstantFromAStaticCallIsCountedInJava() {
        var db = new CapturingDatabase();
        db.from(Sample.class).where(s -> s.id() < Instant.now().getEpochSecond()).list();

        assertTrue(db.sql().endsWith(" WHERE Sample.id < ?"), db.sql());
        assertTrue(db.params().getFirst() instanceof Long, String.valueOf(db.params()));
    }

    @Test
    void anInstantReadFromACapturedRecordIsCountedInJava() {
        var db = new CapturingDatabase();
        var window = new Window(Instant.parse("2026-02-01T00:00:00.500Z"));
        db.from(Sample.class).where(s -> s.id() > window.start().getEpochSecond()).list();

        assertTrue(db.sql().endsWith(" WHERE Sample.id > ?"), db.sql());
        assertEquals(List.of(window.start().getEpochSecond()), db.params());
    }

    @Test
    void anInstantReadFromAFieldOfACapturedObjectIsCountedInJava() {
        var db = new CapturingDatabase();
        var holder = new Holder();
        db.from(Sample.class).list(s -> s.id() - holder.start.toEpochMilli());

        assertTrue(db.sql().startsWith("SELECT Sample.id - ? FROM"), db.sql());
        assertEquals(List.of(holder.start.toEpochMilli()), db.params());
    }

    @Test
    void theOtherInstantMethodsStillWork() {
        var db = new CapturingDatabase();
        var start = Instant.parse("2026-01-01T00:00:00Z");
        db.from(Sample.class).where(s -> s.time().isAfter(start)).list();

        assertTrue(db.sql().endsWith(" WHERE Sample.time > ?"), db.sql());
    }

    /**
     * The dialects count as if the stored wall-clock time were UTC. When instants are stored in another zone, the
     * generator takes that zone's offset off the count, as a literal; in UTC it adds nothing.
     */
    @Test
    void anInstantZoneAheadOfUtcIsTakenOffTheCount() {
        var db = new CapturingDatabase();
        db.from(Sample.class).list(s -> s.time().getEpochSecond());
        var sql = SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.POSTGRESQL, ZoneOffset.ofHoursMinutes(5, 30)).sql();
        assertEquals("SELECT (CAST(FLOOR(EXTRACT(EPOCH FROM Sample.time)) AS BIGINT) - 19800) FROM Sample", sql);
    }

    @Test
    void anInstantZoneBehindUtcIsAddedToTheCountInMillis() {
        var db = new CapturingDatabase();
        db.from(Sample.class).list(s -> s.time().toEpochMilli());
        var sql = SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.MARIADB, ZoneOffset.ofHours(-5)).sql();
        assertEquals("SELECT (FLOOR(TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', Sample.time) / 1000) + 18000000) FROM Sample", sql);
    }

    @Test
    void utcAddsNothing() {
        var db = new CapturingDatabase();
        db.from(Sample.class).list(s -> s.time().getEpochSecond());
        assertEquals(SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.H2).sql(),
                SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.H2, ZoneOffset.UTC).sql());
    }
}
