package me.legrange.typelink;

/**
 * An {@code UPDATE} of one table being put together: the assignments so far, and the condition that chose the rows.
 * It has no way back to {@code list()} or any other read, because what is being built is no longer a query.
 */
public sealed interface Update1<T1> permits SetLink1 {

    /**
     * Assigns a value to a column. The column is given as a method reference, the value as a plain Java value; it is
     * bound as a parameter, never written into the SQL text. A {@code null} value sets the column to {@code NULL}.
     *
     * @throws me.legrange.typelink.sql.parser.QueryParseException if the method reference is not a column of the table, or the column is set twice
     */
    <V> Update1<T1> set(SelectFunction1<T1, V> column, V value);

    /**
     * Assigns the result of an expression over the row to a column, evaluated by the database for each row, for
     * example {@code setExpr(Invoice::total, i -> i.total() * 2)}. The expression is decoded like a projection, so the
     * same operators work, and anything that is not a column is evaluated in Java while the query is built and bound.
     */
    <V> Update1<T1> setExpr(SelectFunction1<T1, V> column, SelectFunction1<T1, V> value);

    /**
     * Runs the update and returns how many rows were changed. Outside a {@code transaction} it runs in one of its
     * own, so it is committed whatever auto-commit state the connection arrives in.
     */
    int update() throws QueryException;
}
