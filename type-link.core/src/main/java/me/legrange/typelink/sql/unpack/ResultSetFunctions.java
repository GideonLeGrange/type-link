package me.legrange.typelink.sql.unpack;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

public final class ResultSetFunctions {

    private static final Map<Class<?>, ColumnReader<?>> functions = new HashMap<>();

    static {
        functions.put(BigDecimal.class, ResultSet::getBigDecimal);
        functions.put(Double.class, ResultSet::getDouble);
        functions.put(Float.class, ResultSet::getFloat);
        functions.put(Integer.class, ResultSet::getInt);
        functions.put(Long.class, ResultSet::getLong);
        functions.put(Short.class, ResultSet::getShort);
        functions.put(Byte.class, ResultSet::getByte);
        functions.put(Boolean.class, ResultSet::getBoolean);
        functions.put(Character.class, (rs, index) -> readChar(rs, index, null));
        functions.put(Double.TYPE, ResultSet::getDouble);
        functions.put(Float.TYPE, ResultSet::getFloat);
        functions.put(Long.TYPE, ResultSet::getLong);
        functions.put(Integer.TYPE, ResultSet::getInt);
        functions.put(Short.TYPE, ResultSet::getShort);
        functions.put(Byte.TYPE, ResultSet::getByte);
        functions.put(Boolean.TYPE, ResultSet::getBoolean);
        // Like getInt() and friends, a NULL becomes the type's zero value for a primitive.
        functions.put(Character.TYPE, (rs, index) -> readChar(rs, index, '\0'));
        functions.put(String.class, ResultSet::getString);
        functions.put(LocalTime.class, (rs, index) -> rs.getObject(index, LocalTime.class));
        functions.put(BigInteger.class, (rs, index) -> {
            var value = rs.getBigDecimal(index);
            return value == null ? null : value.toBigInteger();
        });
        functions.put(LocalDate.class, (rs, index) -> rs.getObject(index, LocalDate.class));
        functions.put(LocalDateTime.class, (rs, index) -> rs.getObject(index, LocalDateTime.class));
        // Instant and Date are not in this map: they are read in the database's instant zone; see instantReader.
    }

    /**
     * The reader for a column that holds an instant ({@link Instant} or {@link java.util.Date}) as the wall-clock time
     * in {@code zone}, the way {@code SqlDatabase} binds one.
     *
     * <p>Up to 2.1 these were read with {@code getTimestamp}, which takes the wall-clock time to be in the JVM's
     * default zone. A value then meant a different instant on a machine in another zone, and disagreed with data
     * written by anything that stores instants in a fixed zone. The zone is now the database's choice
     * ({@code DatabaseBuilder.instantZone}, UTC unless it says otherwise), and the JVM's zone plays no part.
     */
    private static ColumnReader<?> instantReader(Class<?> type, ZoneOffset zone) {
        if (type == Instant.class) {
            return (rs, index) -> {
                var wallClock = rs.getObject(index, LocalDateTime.class);
                return wallClock == null ? null : wallClock.toInstant(zone);
            };
        }
        return (rs, index) -> {
            var wallClock = rs.getObject(index, LocalDateTime.class);
            return wallClock == null ? null : Date.from(wallClock.toInstant(zone));
        };
    }

    private static boolean isInstant(Class<?> type) {
        return type == Instant.class || type == Date.class;
    }

    private static Character readChar(ResultSet rs, int index, Character ifNull) throws SQLException {
        var value = rs.getString(index);
        if (value == null) {
            return ifNull;
        }
        // an empty string is a real value, distinct from SQL NULL - some character columns (e.g. ObjDB's) can't
        // store the character with code 0 as itself, and use this to mean that character instead
        if (value.isEmpty()) {
            return 0;
        }
        return value.charAt(0);
    }

    /**
     * Readers for a column that may hold NULL, keyed by the boxed type that says so.
     *
     * <p>{@code ResultSet.getInt} and its relatives answer 0 (or false) for a NULL, so a boxed
     * {@code Integer} read through them can never be null. These ask {@code wasNull()} afterwards, which every
     * driver supports. {@link #functions} keeps the plain readers for the primitive types, where there is no
     * null to return, and for computed values.
     */
    private static final Map<Class<?>, ColumnReader<?>> nullable = new HashMap<>();

    static {
        nullable.put(Double.class, nullable(ResultSet::getDouble));
        nullable.put(Float.class, nullable(ResultSet::getFloat));
        nullable.put(Integer.class, nullable(ResultSet::getInt));
        nullable.put(Long.class, nullable(ResultSet::getLong));
        nullable.put(Short.class, nullable(ResultSet::getShort));
        nullable.put(Byte.class, nullable(ResultSet::getByte));
        nullable.put(Boolean.class, nullable(ResultSet::getBoolean));
    }

    private static <T> ColumnReader<T> nullable(ColumnReader<T> reader) {
        return (rs, index) -> {
            var value = reader.read(rs, index);
            return rs.wasNull() ? null : value;
        };
    }

    /**
     * The reader for a value the query computes (a constant, an aggregate, arithmetic). A number is always read
     * as a number: a primitive and its boxed type read alike, and a NULL comes back as zero.
     */
    public static ColumnReader<?> getColumnReader(Class<?> type, ZoneOffset instantZone) {
       if (isInstant(type)) {
           return instantReader(type, instantZone);
       }
       if (functions.containsKey(type)) {
           return functions.get(type);
       }
       return ResultSet::getObject;
    }

    /**
     * The reader for a table column of the declared type. A primitive type has no null, so it reads as a plain
     * number; a boxed type means the column may be NULL, and keeps it as null.
     */
    public static ColumnReader<?> getDeclaredColumnReader(Class<?> declared, ZoneOffset instantZone) {
        if (nullable.containsKey(declared)) {
            return nullable.get(declared);
        }
        return getColumnReader(declared, instantZone);
    }

    /** {@link #getColumnReader(Class, ZoneOffset)} with instants in UTC, the default. */
    public static ColumnReader<?> getColumnReader(Class<?> type) {
        return getColumnReader(type, ZoneOffset.UTC);
    }

    /** {@link #getDeclaredColumnReader(Class, ZoneOffset)} with instants in UTC, the default. */
    public static ColumnReader<?> getDeclaredColumnReader(Class<?> declared) {
        return getDeclaredColumnReader(declared, ZoneOffset.UTC);
    }

}