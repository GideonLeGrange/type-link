package me.legrange.typelink.lambda.structure;

/** Java's integer {@code %}: {@code IREM} or {@code LREM}. */
public record Remainder(Class<?> type, Value left, Value right) implements BinaryOperator {

}
