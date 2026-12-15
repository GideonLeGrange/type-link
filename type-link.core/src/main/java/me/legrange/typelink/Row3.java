package me.legrange.typelink;

public sealed interface Row3<V1, V2, V3> extends Row permits RowValues.Values3 {

    /** A row of these values, in this order. Any of them may be {@code null}. */
    static <V1, V2, V3> Row3<V1, V2, V3> of(V1 v1, V2 v2, V3 v3) {
        return new RowValues.Values3<>(v1, v2, v3);
    }

    V1 v1();

    V2 v2();

    V3 v3();
}
