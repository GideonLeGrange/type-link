package me.legrange.typelink.sql.unpack;

import me.legrange.typelink.Row;
import me.legrange.typelink.Row1;
import me.legrange.typelink.Row2;
import me.legrange.typelink.Row3;
import me.legrange.typelink.Row4;

import java.util.List;

/**
 * Makes a {@link Row} of the right arity from the values of one result row.
 *
 * <p>Rows used to be dynamic proxies here. Their {@code equals} compared a row with its own values, so every row
 * equalled every object, and comparing query results in tests checked only how many rows there were. They are now the
 * records behind {@code Row1.of} to {@code Row4.of}, which compare by value.
 */
public final class Rows {

    @SuppressWarnings("unchecked")
    public static <R extends Row> R makeRow(List<?> values) {
        return (R) switch (values.size()) {
            case 1 -> Row1.of(values.get(0));
            case 2 -> Row2.of(values.get(0), values.get(1));
            case 3 -> Row3.of(values.get(0), values.get(1), values.get(2));
            case 4 -> Row4.of(values.get(0), values.get(1), values.get(2), values.get(3));
            default -> throw new SqlRowException("Can't make row of size " + values.size() + ". BUG!");
        };
    }

    public static <R extends Row> R makeRow(Object[] values) {
        // Arrays.asList, not List.of: a column may be null
        return makeRow(java.util.Arrays.asList(values));
    }

    private Rows() {
    }
}
