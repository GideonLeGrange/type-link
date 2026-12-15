package me.legrange.typelink.sql.structure;

/**
 * Java's integer {@code %}, written {@code MOD(left, right)}. On H2, MariaDB, MySQL and PostgreSQL the result takes the
 * sign of the dividend, as Java's does, so no dialect is needed. Floating-point {@code %} is not decoded.
 *
 * @param type the Java type of the operation, {@code Integer} or {@code Long}
 */
public record SqlRemainder(Class<?> type, SqlColumn left, SqlColumn right) implements SqlOperation {
}
