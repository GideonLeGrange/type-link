package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static database.testing.WriteSupport.execute;
import static database.testing.WriteSupport.product;
import static database.testing.WriteSupport.sql;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Instants are stored as their wall-clock time in a fixed zone - UTC unless the database is built with another - and
 * nothing else decides what a stored value means: not the JVM's zone, not the session's.
 *
 * <p>The rows are written as SQL literals, not through type-link, so the test checks type-link against that external
 * convention (the one HeliORM writes) rather than against itself. Filters, epoch counts and reading the value back
 * must all agree with the instant the literal stands for. The suite's sessions are in Tokyo time (see
 * {@code TestContainerDatabase}), and CI also runs the JVM in New York, so a dependence on either zone shows here.
 *
 * <p>Up to 2.1 type-link bound and read instants in the JVM's zone and counted epoch seconds in the session's. With the
 * JVM on Africa/Johannesburg, a filter over UTC-stored data lost two hours of rows.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7240_InstantZone extends DatabaseTest {

    public record Clocked(Integer id, Instant time) {
    }

    /** Each row's literal wall-clock time, and the instant it stands for in UTC. */
    private static final List<String> WALL_CLOCK = List.of(
            "2026-12-01 10:15:30",
            "2026-12-01 10:15:40.500",
            "2026-07-16 23:59:59.999",
            "1969-12-31 23:59:59.300",      // before 1970, with a fraction that must round down
            "2026-12-01 10:15:30.999999",   // a fraction that must not round up to the next second
            "1969-12-31 23:59:59.999999");  // must count as -1, not 0

    private static final List<Instant> UTC = List.of(
            Instant.parse("2026-12-01T10:15:30Z"),
            Instant.parse("2026-12-01T10:15:40.500Z"),
            Instant.parse("2026-07-16T23:59:59.999Z"),
            Instant.parse("1969-12-31T23:59:59.300Z"),
            Instant.parse("2026-12-01T10:15:30.999999Z"),
            Instant.parse("1969-12-31T23:59:59.999999Z"));

    @BeforeEach
    void rebuild(TestDatabase db) {
        // microseconds, the finest any of them stores, so the epoch arithmetic is checked at full precision
        var type = product(db).equals("MariaDB") ? "DATETIME(6)" : "TIMESTAMP(6)";
        execute(db, "DROP TABLE IF EXISTS Clocked", "CREATE TABLE Clocked (id INT, time " + type + ")");
        for (var i = 0; i < WALL_CLOCK.size(); i++) {
            execute(db, "INSERT INTO Clocked VALUES (" + (i + 1) + ", '" + WALL_CLOCK.get(i) + "')");
        }
    }

    private static List<Instant> readBack(TestDatabase db, ZoneOffset zone) {
        return sql(db, zone).from(Clocked.class).orderBy(Clocked::id).list(Clocked::time);
    }

    @TestTemplate
    public void aValueReadsBackAsTheInstantItsWallClockTimeIsInUtc(TestDatabase db) {
        assertThat(readBack(db, ZoneOffset.UTC)).isEqualTo(UTC);
        // UTC is the default
        assertThat(sql(db).from(Clocked.class).orderBy(Clocked::id).list(Clocked::time)).isEqualTo(UTC);
    }

    @TestTemplate
    public void aFilterOnACapturedInstantComparesWithTheStoredInstant(TestDatabase db) {
        var rangeStart = Instant.parse("2026-12-01T10:15:35Z");
        assertThat(sql(db).from(Clocked.class).where(r -> r.time().isAfter(rangeStart)).orderBy(Clocked::id).list(Clocked::id))
                .containsExactly(2);
        var exactly = UTC.getFirst();
        assertThat(sql(db).from(Clocked.class).where(r -> r.time().equals(exactly)).list(Clocked::id))
                .containsExactly(1);
    }

    @TestTemplate
    public void epochCountsAreThoseOfTheStoredInstant(TestDatabase db) {
        assertThat(sql(db).from(Clocked.class).orderBy(Clocked::id).list(r -> r.time().getEpochSecond()))
                .isEqualTo(UTC.stream().map(Instant::getEpochSecond).toList());
        assertThat(sql(db).from(Clocked.class).orderBy(Clocked::id).list(r -> r.time().toEpochMilli()))
                .isEqualTo(UTC.stream().map(Instant::toEpochMilli).toList());
    }

    @TestTemplate
    public void aValueWrittenByTypeLinkIsStoredAsUtcWallClockTime(TestDatabase db) {
        var written = Instant.parse("2026-03-04T05:06:07.890Z");
        sql(db).insert(new Clocked(99, written));
        assertThat(sql(db).from(Clocked.class).where(r -> r.id() == 99).list(r -> r.time().toEpochMilli()))
                .containsExactly(written.toEpochMilli());
        // read with plain SQL, outside type-link, the stored wall-clock time is the instant's in UTC
        try (var con = db.getConnection(); var stmt = con.createStatement();
             var rs = stmt.executeQuery("SELECT COUNT(*) FROM Clocked WHERE id = 99 AND time = '2026-03-04 05:06:07.890'")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(1);
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
        assertThat(sql(db).from(Clocked.class).where(r -> r.id() == 99).list(Clocked::time)).containsExactly(written);
        assertThat(sql(db).from(Clocked.class)
                .where(r -> r.time().equals(Instant.parse("2026-03-04T05:06:07.890Z"))).list(Clocked::id))
                .containsExactly(99);
    }

    /**
     * Another instant zone gives the same wall-clock times other instants: a reading at 10:15:30 stored in +05:30 is
     * 04:45:30Z. Filters, epoch counts and reading back all move with it, so the zone is applied everywhere.
     */
    @TestTemplate
    public void anotherInstantZoneIsAppliedEverywhere(TestDatabase db) {
        var zone = ZoneOffset.ofHoursMinutes(5, 30);
        var shifted = UTC.stream().map(i -> i.minusSeconds(zone.getTotalSeconds())).toList();
        var local = sql(db, zone);

        assertThat(readBack(db, zone)).isEqualTo(shifted);
        assertThat(local.from(Clocked.class).orderBy(Clocked::id).list(r -> r.time().getEpochSecond()))
                .isEqualTo(shifted.stream().map(Instant::getEpochSecond).toList());
        assertThat(local.from(Clocked.class).orderBy(Clocked::id).list(r -> r.time().toEpochMilli()))
                .isEqualTo(shifted.stream().map(Instant::toEpochMilli).toList());
        var rangeStart = Instant.parse("2026-12-01T04:45:35Z");
        assertThat(local.from(Clocked.class).where(r -> r.time().isAfter(rangeStart)).list(Clocked::id))
                .containsExactly(2);
    }
}
