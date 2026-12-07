package me.legrange.typelink.sql.structure;

/**
 * One {@code column = value} of an {@code UPDATE}'s {@code SET}. The column is always a plain column of the updated
 * table, because the left-hand side of an assignment cannot be anything else; the value can be any column-like
 * expression, from a bound constant to arithmetic on the row's own columns.
 */
public record SqlAssignment(SqlTableColumn column, SqlColumn value) {
}
