package me.legrange.typelink.sql.structure;

/**
 * A {@code DELETE} from one table. It is its own model, not a {@link SqlQuery} with the select list ignored: joins,
 * grouping, ordering and limits cannot be written in it at all, so nothing downstream has to refuse them.
 */
public record SqlDelete(SqlTableRef table, SqlWhere where) {
}
