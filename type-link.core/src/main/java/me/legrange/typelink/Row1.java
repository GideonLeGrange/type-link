package me.legrange.typelink;

public sealed interface Row1<V1> extends Row permits RowValues.Values1 {

    /** A row of these values, in this order. Any of them may be {@code null}. */
    static <V1> Row1<V1> of(V1 v1) {
        return new RowValues.Values1<>(v1);
    }

    V1 v1();

}
