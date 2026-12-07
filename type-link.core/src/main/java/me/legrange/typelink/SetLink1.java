package me.legrange.typelink;

import me.legrange.typelink.lambda.parser.LambdaParser;
import me.legrange.typelink.lambda.structure.Lambda;
import me.legrange.typelink.sql.parser.LambdaValues;

import java.io.Serializable;

final class SetLink1<T1> extends Link1<T1> implements Update1<T1>, SetLink {

    private final Lambda valueLambda;
    private final Object value;

    private SetLink1(Link left, Serializable column, Lambda valueLambda, Object value) {
        super(left, column);
        this.valueLambda = valueLambda;
        this.value = value;
    }

    /** Assigns a plain Java value. */
    static <T1, V> SetLink1<T1> assigning(Link left, SelectFunction1<T1, V> column, V value) {
        return new SetLink1<>(left, column, null, value);
    }

    /**
     * Assigns an expression over the row. It is decoded here, like every other lambda in a chain, so a lambda that
     * cannot be decoded fails at the call to {@code setExpr} and not at {@code update()}.
     */
    static <T1, V> SetLink1<T1> computing(Link left, SelectFunction1<T1, V> column, SelectFunction1<T1, V> expression) {
        var lambda = LambdaValues.resolve(left.database().mapper(), left.tables(), LambdaParser.parse(expression));
        return new SetLink1<>(left, column, lambda, null);
    }

    @Override
    public Lambda valueLambda() {
        return valueLambda;
    }

    @Override
    public Object value() {
        return value;
    }

    @Override
    public <V> Update1<T1> set(SelectFunction1<T1, V> column, V value) {
        return assigning(this, column, value);
    }

    @Override
    public <V> Update1<T1> setExpr(SelectFunction1<T1, V> column, SelectFunction1<T1, V> value) {
        return computing(this, column, value);
    }

    @Override
    public int update() {
        return database().update(this);
    }
}
