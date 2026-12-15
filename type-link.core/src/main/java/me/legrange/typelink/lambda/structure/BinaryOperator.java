package me.legrange.typelink.lambda.structure;

public sealed interface BinaryOperator extends Operator permits Add, Divide, Multiply, Remainder, Subtract {

    Value left();

    Value right();

}
