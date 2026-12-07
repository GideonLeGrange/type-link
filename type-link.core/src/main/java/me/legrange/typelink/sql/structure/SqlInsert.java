package me.legrange.typelink.sql.structure;

import java.util.List;

/**
 * An {@code INSERT} of one row into one table. The values are {@link SqlConstant}s, so every one of them is bound as
 * a parameter. A batch of rows is a list of these, which all have the same columns and so the same SQL text.
 */
public record SqlInsert(SqlTableRef table, List<SqlAssignment> assignments) {
}
