package me.legrange.typelink;

import me.legrange.typelink.lambda.structure.Lambda;

/**
 * The assignment a {@code set} or {@code setExpr} call adds to an update. The column it assigns is the link's own
 * {@link Link#lambda()}; this is the other half.
 */
public sealed interface SetLink permits SetLink1 {

    /** The decoded expression for a {@code setExpr}, or {@code null} when the value is a plain Java value. */
    Lambda valueLambda();

    /** The plain Java value of a {@code set}. Meaningful only when {@link #valueLambda()} is {@code null}. */
    Object value();
}
