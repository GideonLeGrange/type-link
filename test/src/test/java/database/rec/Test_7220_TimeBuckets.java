package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import me.legrange.typelink.Row4;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static database.testing.WriteSupport.execute;
import static database.testing.WriteSupport.product;
import static database.testing.WriteSupport.sql;
import static me.legrange.typelink.Selects.avg;
import static me.legrange.typelink.Selects.max;
import static me.legrange.typelink.Selects.min;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Down-sampling a time series in SQL: the rows of a time range are grouped into equal buckets of time, and each bucket
 * gives its minimum, average and maximum, the points of a graph. It needs everything else in this release together:
 * epoch seconds of a time, arithmetic that keeps Java's grouping, integer division that truncates on every database,
 * a four-column projection, and a grouping by an expression with bound values that PostgreSQL accepts.
 *
 * <p>The range does not start on a bucket boundary and the bucket is not a multiple of the sample interval, so a lost
 * bracket ({@code t - from / bucket}) or a decimal division puts every row in a group of its own instead of 7.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7220_TimeBuckets extends DatabaseTest {

    public record Measurement(String series, Instant time, String status, Long average, Long minimum, Long maximum) {
    }

    private static final Instant START = Instant.parse("2026-06-15T10:00:03Z");
    private static final Instant RANGE_START = Instant.parse("2026-06-15T10:00:00Z");
    private static final Instant RANGE_END = RANGE_START.plus(Duration.ofHours(2));

    private static List<Measurement> measurements() {
        var list = new ArrayList<Measurement>();
        for (var i = 0; i < 800; i++) {
            var time = START.plusSeconds(10L * i);
            Long average = i % 50 == 7 ? null : 1_000_000L + (i * 7919L) % 50_000;
            var minimum = average == null ? null : average - (i % 13) * 1000;
            var maximum = average == null ? null : average + (i % 17) * 1000;
            list.add(new Measurement("a", time, average == null ? "MISSING" : "DATA", average, minimum, maximum));
            list.add(new Measurement("b", time, "DATA", 5L, 5L, 5L));
        }
        return list;
    }

    @BeforeEach
    void rebuild(TestDatabase db) {
        var time = product(db).equals("MariaDB") ? "DATETIME" : "TIMESTAMP";
        execute(db,
                "DROP TABLE IF EXISTS Measurement",
                "CREATE TABLE Measurement (series VARCHAR(36) NOT NULL, time " + time + " NOT NULL, status VARCHAR(16) NOT NULL, "
                        + "average BIGINT, minimum BIGINT, maximum BIGINT)");
        sql(db).insertAll(measurements());
    }

    @TestTemplate
    public void bucketsAreTheSameAsJavaMakesThem(TestDatabase db) {
        var series = "a";
        long from = RANGE_START.getEpochSecond();
        long bucket = Duration.between(RANGE_START, RANGE_END).getSeconds() / 7;

        List<Row4<Long, Long, Double, Long>> points = sql(db).from(Measurement.class)
                .where(r -> r.series().equals(series) && r.time().isAfter(RANGE_START) && r.time().isBefore(RANGE_END))
                .groupBy(r -> (r.time().getEpochSecond() - from) / bucket)
                .orderBy(r -> (r.time().getEpochSecond() - from) / bucket)
                .list(r -> (r.time().getEpochSecond() - from) / bucket,
                        r -> min(r.minimum()),
                        r -> avg(r.average()),
                        r -> max(r.maximum()));

        Map<Long, List<Measurement>> groups = measurements().stream()
                .filter(m -> m.series().equals(series) && m.time().isAfter(RANGE_START) && m.time().isBefore(RANGE_END))
                .collect(Collectors.groupingBy(m -> (m.time().getEpochSecond() - from) / bucket, TreeMap::new, Collectors.toList()));

        assertThat(points).extracting(Row4::v1).containsExactlyElementsOf(groups.keySet());
        assertThat(points).hasSize(7);
        for (var point : points) {
            var rows = groups.get(point.v1());
            assertThat(point.v2()).isEqualTo(rows.stream().map(Measurement::minimum).filter(Objects::nonNull).min(Long::compare).orElseThrow());
            assertThat(point.v3()).isCloseTo(rows.stream().map(Measurement::average).filter(Objects::nonNull).mapToLong(Long::longValue).average().orElseThrow(), within(1e-3)); // MariaDB keeps 4 decimals of an AVG
            assertThat(point.v4()).isEqualTo(rows.stream().map(Measurement::maximum).filter(Objects::nonNull).max(Long::compare).orElseThrow());
        }
    }
}
