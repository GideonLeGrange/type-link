package me.legrange.typelink;

public sealed interface Where1<T1> extends Limit1<T1> permits WhereLink1 {

    And1<T1> and(QueryPredicate1<T1> clause);

    Or1<T1> or(QueryPredicate1<T1> clause);

    GroupBy1<T1> groupBy(SelectFunction1<T1, ?> function);

    GroupBy1<T1> groupBy(SelectFunction1<T1, ?> function1, SelectFunction1<T1, ?> function2);

    GroupBy1<T1> groupBy(SelectFunction1<T1, ?> function1, SelectFunction1<T1, ?> function2, SelectFunction1<T1, ?> function3);

    OrderBy1<T1> orderBy(SelectFunction1<T1, ?> function1);

    OrderBy1<T1> orderByDescending(SelectFunction1<T1, ?> function1);

    Limit1<T1> limit(int limit);

    Limit1<T1> limit(int limit, int offset);

    Distinct1<T1> distinct();

    /**
     * Deletes the rows that match the {@code where} (and any {@code and}/{@code or}) so far and returns how many rows
     * were deleted. There is deliberately no way to call this without a condition; use {@link From1#deleteAll()} to
     * say that every row should go.
     */
    int delete() throws QueryException;

    /**
     * Starts an update of the rows that match the {@code where} (and any {@code and}/{@code or}) so far. Use
     * {@link From1#setAll} to update every row.
     */
    <V> Update1<T1> set(SelectFunction1<T1, V> column, V value);

    /** Like {@link #set} with an expression over the row; see {@link Update1#setExpr}. */
    <V> Update1<T1> setExpr(SelectFunction1<T1, V> column, SelectFunction1<T1, V> value);

}
