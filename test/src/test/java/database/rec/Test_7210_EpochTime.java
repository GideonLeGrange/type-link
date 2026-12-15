package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;

import java.time.Instant;
import java.util.List;

import static database.testing.WriteSupport.execute;
import static database.testing.WriteSupport.product;
import static database.testing.WriteSupport.sql;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code getEpochSecond()} and {@code toEpochMilli()} of a time column give on the database what they give in Java of
 * the value read back. Values are stored as UTC wall-clock time, so neither the JVM's zone nor the session's takes part;
 * {@link Test_7240_InstantZone} checks that against rows written outside type-link, and before 1970.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7210_EpochTime extends DatabaseTest {

    public record Sample(Integer id, Instant time) {
    }

    private static final List<Sample> SAMPLES = List.of(
            new Sample(1, Instant.parse("2026-01-15T12:00:00Z")),
            new Sample(2, Instant.parse("2026-07-16T12:00:00.700Z")),   // a fraction that rounding would get wrong
            new Sample(3, Instant.parse("2026-10-17T23:59:59.999Z")),
            new Sample(4, Instant.parse("1999-12-18T06:30:15.250Z")),
            new Sample(5, Instant.parse("2037-03-19T18:45:00Z")));

    @BeforeEach
    void rebuild(TestDatabase db) {
        var type = product(db).equals("MariaDB") ? "DATETIME(3)" : "TIMESTAMP(3)";
        execute(db, "DROP TABLE IF EXISTS Sample", "CREATE TABLE Sample (id INT, time " + type + ")");
        sql(db).insertAll(SAMPLES);
    }

    private static List<Instant> readBack(TestDatabase db) {
        return sql(db).from(Sample.class).orderBy(Sample::id).list(Sample::time);
    }

    @TestTemplate
    public void epochSecondsAreJavasOfTheValueReadBack(TestDatabase db) {
        assertThat(readBack(db)).isEqualTo(SAMPLES.stream().map(Sample::time).toList());
        assertThat(sql(db).from(Sample.class).orderBy(Sample::id).list(s -> s.time().getEpochSecond()))
                .isEqualTo(readBack(db).stream().map(Instant::getEpochSecond).toList());
    }

    @TestTemplate
    public void epochMillisAreJavasOfTheValueReadBack(TestDatabase db) {
        assertThat(sql(db).from(Sample.class).orderBy(Sample::id).list(s -> s.time().toEpochMilli()))
                .isEqualTo(readBack(db).stream().map(Instant::toEpochMilli).toList());
    }

    @TestTemplate
    public void anEpochCountInAPredicate(TestDatabase db) {
        var threshold = Instant.parse("2026-07-16T12:00:00Z").getEpochSecond();
        assertThat(sql(db).from(Sample.class).where(s -> s.time().getEpochSecond() == threshold).list(Sample::id))
                .containsExactly(2);
    }

    @TestTemplate
    public void anEpochCountInArithmetic(TestDatabase db) {
        long from = Instant.parse("2026-01-01T00:00:00Z").getEpochSecond();
        long day = 86_400;
        assertThat(sql(db).from(Sample.class).orderBy(Sample::id).list(s -> (s.time().getEpochSecond() - from) / day))
                .isEqualTo(readBack(db).stream().map(t -> (t.getEpochSecond() - from) / day).toList());
    }
}
