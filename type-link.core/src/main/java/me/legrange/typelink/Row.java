package me.legrange.typelink;

/**
 * One row of a query that returns more than one value per row: {@link Row2} to {@link Row4} for a projection of several
 * columns or a query over several tables, {@link Row1} where a single value still needs to be a row.
 *
 * <p>Rows are values. Two rows are equal when they have the same number of columns and their values are equal column
 * by column, and equal rows have equal hash codes, so rows can be compared in tests and kept in sets and maps. Every
 * row is one of the records behind {@code Row1.of(...)} to {@code Row4.of(...)}: the interfaces are sealed, so this
 * holds for every row there is. A column whose value is an array is compared by identity, as a record compares one.
 *
 * <p>Before 2.1 rows were dynamic proxies, whose {@code equals} compared a row with itself and so said that any two
 * rows were equal, and whose {@code hashCode} threw. A proxy cannot implement a sealed interface, which is why these
 * were not sealed.
 */
public sealed interface Row permits Row1, Row2, Row3, Row4 {

    /**
     * The value in {@code column}, counted from 0.
     *
     * @throws IndexOutOfBoundsException when the row has no such column
     */
    Object get(int column);

    /**
     * Never worked: rows were always created without the information this needs, so it threw for every function.
     *
     * @deprecated read the row's values with {@code v1()} to {@code v4()} or {@link #get(int)}.
     * @throws UnsupportedOperationException always
     */
    @Deprecated(since = "2.1", forRemoval = true)
    default Object get(SelectFunction function) {
        throw new UnsupportedOperationException("Row.get(SelectFunction) is not supported; use v1()..v4() or get(int)");
    }

    /** The number of values in the row. */
    int columCount();
}
