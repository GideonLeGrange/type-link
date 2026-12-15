package me.legrange.typelink.sql.generator;

import me.legrange.typelink.sql.structure.SqlEpochTime;

import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Locale;

import static java.lang.String.format;

/**
 * The places where the SQL that {@link SqlGenerator} writes differs between databases. Everything that is not here is
 * written the same way for every database, on the assumption that it is portable enough.
 *
 * <p>Each method has a default, and the defaults together are what type-link emitted before dialects existed:
 * {@code LIMIT n OFFSET m}, {@code FULL OUTER JOIN} and {@code /} for every division. A dialect overrides only what its
 * database does differently. The set of methods is kept deliberately small: a method is added when a real database
 * needs it, not in advance. {@code CONCAT(...)} is not in the set because every supported database has it, whereas
 * the standard {@code ||} operator is read as logical OR by MySQL and MariaDB.
 *
 * <p>Three dialects are provided: {@link #H2}, {@link #MARIADB} (which is also right for MySQL) and
 * {@link #POSTGRESQL}. A database built without a dialect picks one of these with {@link #detect}, and falls back to
 * {@link #DEFAULT} for any other product.
 *
 * <p>Whatever a method returns is spliced into the SQL as literal text, so an implementation must build it from its
 * arguments only, never from data.
 */
public interface Dialect {

    /**
     * What type-link emitted before dialects existed. It has no way to count epoch seconds, and writes integer
     * division as {@code /}, which is a decimal division on MariaDB and MySQL.
     */
    Dialect DEFAULT = new Dialect() {
        @Override
        public String toString() {
            return "Dialect.DEFAULT";
        }
    };

    /** H2, in its native mode. */
    Dialect H2 = new Dialect() {
        @Override
        public String epochTime(String operand, SqlEpochTime.Unit unit) {
            // EXTRACT(EPOCH ...) of a zone-less TIMESTAMP counts its wall-clock time as UTC, whatever the session's zone.
            return epochFromSeconds("EXTRACT(EPOCH FROM " + operand + ")", unit);
        }

        @Override
        public String toString() {
            return "Dialect.H2";
        }
    };

    /** PostgreSQL. */
    Dialect POSTGRESQL = new Dialect() {
        @Override
        public String epochTime(String operand, SqlEpochTime.Unit unit) {
            // EXTRACT(EPOCH ...) of a TIMESTAMP WITHOUT TIME ZONE counts its wall-clock time as UTC, whatever the
            // session's zone.
            return epochFromSeconds("EXTRACT(EPOCH FROM " + operand + ")", unit);
        }

        @Override
        public String toString() {
            return "Dialect.POSTGRESQL";
        }
    };

    /** MariaDB, and MySQL, which agrees with it on everything here. */
    Dialect MARIADB = new Dialect() {
        @Override
        public boolean supportsFullOuterJoin() {
            return false;
        }

        @Override
        public String integerDivision() {
            // "/" gives a DECIMAL here: 7 / 2 = 3.5000. DIV truncates toward zero, as Java does.
            return "DIV";
        }

        @Override
        public String epochTime(String operand, SqlEpochTime.Unit unit) {
            // TIMESTAMPDIFF between two DATETIMEs is wall-clock arithmetic, with no time zone involved. UNIX_TIMESTAMP,
            // used up to 2.1, read the column in the session's zone and was NULL before 1970. TIMESTAMPDIFF truncates
            // toward zero, so the count is taken in microseconds and floored, which rounds down before 1970 as Java does.
            // A division here is rounded to div_precision_increment decimals (4 by default) before FLOOR sees it, so
            // micros / 1000000 turns .999999 into 1.0000. Each step divides by 1000, which needs only 3 decimals.
            var millis = "FLOOR(TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', " + operand + ") / 1000)";
            return switch (unit) {
                case SECONDS -> "FLOOR(" + millis + " / 1000)";
                case MILLISECONDS -> millis;
            };
        }

        @Override
        public String toString() {
            return "Dialect.MARIADB";
        }
    };

    /**
     * The dialect for the database {@code meta} describes: {@link #H2}, {@link #MARIADB} for MariaDB and MySQL,
     * {@link #POSTGRESQL}, or {@link #DEFAULT} for anything else.
     */
    static Dialect detect(DatabaseMetaData meta) throws SQLException {
        var product = meta.getDatabaseProductName();
        if (product == null) {
            return DEFAULT;
        }
        return switch (product.toLowerCase(Locale.ROOT)) {
            case "h2" -> H2;
            case "mariadb", "mysql" -> MARIADB;
            case "postgresql" -> POSTGRESQL;
            default -> DEFAULT;
        };
    }

    /**
     * The text appended to a query that has a {@code limit} call, including the leading space.
     *
     * @param limit  the maximum number of rows
     * @param offset the number of rows to skip, 0 when the caller gave none
     */
    default String limit(int limit, int offset) {
        return format(" LIMIT %d OFFSET %d", limit, offset);
    }

    /**
     * Whether the database has {@code FULL OUTER JOIN}. When it does not, {@code fullJoin} fails with a
     * {@link SqlGenerateException} saying so, instead of sending SQL the database rejects.
     */
    default boolean supportsFullOuterJoin() {
        return true;
    }

    /**
     * The operator for a division Java did in {@code int} or {@code long}, which truncates toward zero. It is written
     * between its operands, with the precedence of {@code /}. The default is {@code /}, which truncates for two integers
     * on H2 and PostgreSQL.
     */
    default String integerDivision() {
        return "/";
    }

    /**
     * An integer expression for the seconds or milliseconds from the wall-clock time {@code 1970-01-01 00:00:00} to the
     * wall-clock time in {@code operand}, rounded down as {@code Instant.getEpochSecond()} and
     * {@code Instant.toEpochMilli()} are. The operand is a zone-less timestamp, and the count must not depend on any
     * time zone - not the session's, not the server's: it is the count as if the wall-clock time were UTC.
     *
     * <p>type-link stores an {@code Instant} as its wall-clock time in the database's instant zone
     * ({@code DatabaseBuilder.instantZone}, UTC by default) and corrects this count by that zone's offset itself, so a
     * dialect never sees a zone. Up to 2.1 the expression read the column in the session's zone, which only agreed with
     * how the value was bound when the session's zone happened to be the JVM's.
     *
     * @param operand the SQL of the time, which must appear exactly once in the result
     * @throws SqlGenerateException when the dialect has no such expression, as {@link #DEFAULT} has not
     */
    default String epochTime(String operand, SqlEpochTime.Unit unit) {
        throw new SqlGenerateException("This dialect cannot convert a time to epoch "
                + unit.name().toLowerCase(Locale.ROOT)
                + ". Choose one that can, such as Dialect.H2, Dialect.MARIADB or Dialect.POSTGRESQL, with DatabaseBuilder.dialect(...)");
    }

    /**
     * The {@code BIGINT} count for {@code unit}, from an expression for the seconds since the epoch that may have a
     * fraction. {@code CAST} alone would round, where Java rounds down.
     */
    private static String epochFromSeconds(String seconds, SqlEpochTime.Unit unit) {
        return switch (unit) {
            case SECONDS -> "CAST(FLOOR(" + seconds + ") AS BIGINT)";
            case MILLISECONDS -> "CAST(FLOOR(" + seconds + " * 1000) AS BIGINT)";
        };
    }
}
