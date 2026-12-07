package me.legrange.typelink.sql.structure;

import java.util.List;

/**
 * An {@code UPDATE} of one table. Like {@link SqlDelete} it has no joins, grouping, ordering or limit, and it always
 * has at least one assignment.
 */
public record SqlUpdate(SqlTableRef table, List<SqlAssignment> assignments, SqlWhere where) {
}
