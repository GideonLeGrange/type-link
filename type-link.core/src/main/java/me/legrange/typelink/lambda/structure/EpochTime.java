package me.legrange.typelink.lambda.structure;

/**
 * {@code Instant.getEpochSecond()} or {@code Instant.toEpochMilli()} called on {@code value}. Both give a {@code long}.
 */
public record EpochTime(Value value, Unit unit) implements FunctionOperator {

    /** Which of the two methods was called. */
    public enum Unit {
        /** {@code getEpochSecond()} */
        SECONDS,
        /** {@code toEpochMilli()} */
        MILLISECONDS
    }

    @Override
    public Class<?> type() {
        return Long.class;
    }
}
