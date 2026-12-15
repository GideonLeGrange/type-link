package me.legrange.typelink.sql.structure;

public sealed interface SqlOperation extends SqlColumn permits SqlAdd, SqlDivide, SqlMultiply, SqlRemainder, SqlSubtract {
    SqlColumn left();

    SqlColumn right();

}
