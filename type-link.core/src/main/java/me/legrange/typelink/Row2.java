package me.legrange.typelink;

public sealed interface Row2<V1, V2> extends Row permits RowValues.Values2 {

    /** A row of these values, in this order. Any of them may be {@code null}. */
    static <V1, V2> Row2<V1, V2> of(V1 v1, V2 v2) {
        return new RowValues.Values2<>(v1, v2);
    }

    V1 v1();

    V2 v2();
}
