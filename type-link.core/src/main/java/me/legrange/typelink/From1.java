package me.legrange.typelink;


public sealed interface From1<T1> extends Limit1<T1> permits FromLink1 {

    Where1<T1> where(QueryPredicate1<T1> clause);

    GroupBy1<T1> groupBy(SelectFunction1<T1, ?> function);

    GroupBy1<T1> groupBy(SelectFunction1<T1, ?> function1, SelectFunction1<T1, ?> function2);

    GroupBy1<T1> groupBy(SelectFunction1<T1, ?> function1, SelectFunction1<T1, ?> function2, SelectFunction1<T1, ?> function3);

    OrderBy1<T1> orderBy(SelectFunction1<T1, ?> function1);

    OrderBy1<T1> orderByDescending(SelectFunction1<T1, ?> function1);

    Limit1<T1> limit(int limit);

    Limit1<T1> limit(int limit, int offset);

    Distinct1<T1> distinct();

    <T2> Join2<T1, T2> join(Class<T2> type, QueryPredicate2<T1, T2> join);

    <T2> Join2<T1, T2> leftJoin(Class<T2> type, QueryPredicate2<T1, T2> join);

    <T2> Join2<T1, T2> rightJoin(Class<T2> type, QueryPredicate2<T1, T2> join);

    <T2> Join2<T1, T2> fullJoin(Class<T2> type, QueryPredicate2<T1, T2> join);

    /**
     * Deletes every row of the table and returns how many rows were deleted. Named differently from
     * {@code delete()} on purpose: a delete without a condition must be written out, so that forgetting the
     * {@code where} is a compile error and not an empty table.
     */
    int deleteAll() throws QueryException;

    /**
     * Starts an update of every row of the table. Named differently from {@code set} on purpose, for the same reason
     * as {@link #deleteAll()}: an update with no condition has to be written out.
     */
    <V> Update1<T1> setAll(SelectFunction1<T1, V> column, V value);

    /** Like {@link #setAll} with an expression over the row; see {@link Update1#setExpr}. */
    <V> Update1<T1> setAllExpr(SelectFunction1<T1, V> column, SelectFunction1<T1, V> value);
}
