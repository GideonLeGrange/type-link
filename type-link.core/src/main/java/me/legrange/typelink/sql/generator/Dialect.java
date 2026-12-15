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
            // The cast reads a zone-less TIMESTAMP in the session time zone, which H2 takes from the JVM.
            return epochFromSeconds("EXTRACT(EPOCH FROM CAST(" + operand + " AS TIMESTAMP WITH TIME ZONE))", unit);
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
            // The cast reads a TIMESTAMP WITHOUT TIME ZONE in the session time zone, which the JDBC driver sets to the
            // JVM's when it connects. Of a TIMESTAMPTZ it changes nothing.
            return epochFromSeconds("EXTRACT(EPOCH FROM CAST(" + operand + " AS TIMESTAMPTZ))", unit);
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
            // UNIX_TIMESTAMP reads a DATETIME in the session time zone. It is NULL before 1970, rather than a wrong
            // number, and it is a DECIMAL when the column has fractions of a second, so it is floored as Java does.
            return switch (unit) {
                case SECONDS -> "FLOOR(UNIX_TIMESTAMP(" + operand + "))";
                case MILLISECONDS -> "FLOOR(UNIX_TIMESTAMP(" + operand + ") * 1000)";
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
     * An expression of SQL type {@code BIGINT} for the seconds or milliseconds since 1970-01-01T00:00:00Z of the time
     * in {@code operand}, rounded down as {@code Instant.getEpochSecond()} and {@code Instant.toEpochMilli()} are.
     *
     * <p>type-link binds an {@code Instant} as {@code Timestamp.from(instant)}, which a column without a time zone
     * stores as the wall-clock time in the JVM's default zone, and reads it back the same way. The expression must read
     * the column in the database session's time zone, so that the count is right whenever the session's zone is the
     * JVM's.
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
