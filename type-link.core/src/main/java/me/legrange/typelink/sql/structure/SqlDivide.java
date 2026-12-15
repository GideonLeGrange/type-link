package me.legrange.typelink.sql.structure;

/**
 * A division. {@code type} is the Java type the division was done in, as the bytecode says: {@code Integer} or
 * {@code Long} for {@code int}/{@code long} division, which truncates, and {@code Float} or {@code Double} otherwise.
 * SQL's {@code /} does not agree across databases about integers (MariaDB and MySQL give a decimal), so the generator
 * needs the type to ask the dialect how to write a truncating division.
 *
 * @param type the Java type of the division, or {@code null} when it is not known, which is written as plain {@code /}
 */
public record SqlDivide(Class<?> type, SqlColumn left, SqlColumn right) implements SqlOperation {

    /** A division of unknown type, written as plain {@code /}, as every division was before 2.1. */
    public SqlDivide(SqlColumn left, SqlColumn right) {
        this(null, left, right);
    }

    /** Whether Java truncated: an {@code int} or {@code long} division. */
    public boolean isIntegral() {
        return type == Integer.class || type == Long.class || type == Short.class || type == Byte.class;
    }
}
