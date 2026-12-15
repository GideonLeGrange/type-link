package me.legrange.typelink.sql.structure;

/**
 * The time in {@code column} as a count of seconds or milliseconds since 1970-01-01T00:00:00Z: what
 * {@code Instant.getEpochSecond()} and {@code Instant.toEpochMilli()} give in Java. Every database writes this
 * differently, so the generator takes the SQL from the {@link me.legrange.typelink.sql.generator.Dialect}.
 */
public record SqlEpochTime(SqlColumn column, Unit unit) implements SqlColumn {

    /** Seconds or milliseconds. */
    public enum Unit {
        SECONDS,
        MILLISECONDS
    }
}
