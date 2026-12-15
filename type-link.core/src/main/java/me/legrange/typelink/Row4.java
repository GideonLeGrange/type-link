package me.legrange.typelink;

public sealed interface Row4<V1, V2, V3, V4> extends Row permits RowValues.Values4 {

    /** A row of these values, in this order. Any of them may be {@code null}. */
    static <V1, V2, V3, V4> Row4<V1, V2, V3, V4> of(V1 v1, V2 v2, V3 v3, V4 v4) {
        return new RowValues.Values4<>(v1, v2, v3, v4);
    }

    V1 v1();

    V2 v2();

    V3 v3();

    V4 v4();
}
