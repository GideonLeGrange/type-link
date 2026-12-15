package me.legrange.typelink.sql.unpack;

import me.legrange.typelink.sql.structure.*;

final class Types {

    private Types() {
    }

    public static Class<?> typeFor(SqlColumn column) {
        return switch (column) {
            case SqlAll _ -> throw new UnpackException("Can't determine type for *. BUG!");
            // A null has no class. It is Object here, and promote() lets the other operand of an operation decide.
            case SqlConstant sqlConstant -> sqlConstant.value() == null ? Object.class : sqlConstant.value().getClass();
            case SqlFunction sqlFunction -> typeFor(sqlFunction);
            case SqlOperation sqlOperation -> typeFor(sqlOperation);
            case SqlTable sqlTable -> sqlTable.type();
            case SqlTableColumn sqlTableColumn -> sqlTableColumn.type();
            case SqlSubSelect subSelect -> typeFor(subSelect.select().select().columns());
            case SqlConcat _ -> String.class;
            case SqlEpochTime _ -> Long.class;
        };
    }

    private static Class<?> typeFor(SqlFunction function) {
        return switch (function) {
            case SqlAvg _ -> Double.class;
            case SqlCount _ -> Long.class;
            case SqlMax sqlMax -> typeFor(sqlMax.parameter());
            case SqlMin sqlMin -> typeFor(sqlMin.parameter());
            case SqlSum sqlSum -> typeFor(sqlSum.parameter());
        };
    }

    private static Class<?> typeFor(SqlOperation column) {
        return switch (column) {
            // The bytecode said what type the division and remainder were done in. Promoting the operands would say
            // the same for numbers, but an operand that is not a number, a nested division say, is better not guessed.
            case SqlDivide(Class<?> type, _, _) when type != null -> type;
            case SqlRemainder(Class<?> type, _, _) when type != null -> type;
            default -> promote(column.left(), column.right());
        };
    }

    /**
     * The type of an operation on two operands. A captured variable that is {@code null} is a {@code NULL} parameter,
     * and the operation is {@code NULL} too, but it still has the type its other operand gives it: {@code id * null} is
     * a number, which is read the way every computed number is read. Taking the type of the null itself would
     * promote to the default of {@code Integer} and read a {@code Long} column's result wrongly.
     */
    private static Class<?> promote(SqlColumn left, SqlColumn right) {
        if (isNull(left)) {
            return typeFor(right);
        }
        if (isNull(right)) {
            return typeFor(left);
        }
        return promoteTypes(typeFor(left), typeFor(right));
    }

    private static boolean isNull(SqlColumn column) {
        return column instanceof SqlConstant constant && constant.value() == null;
    }

    private static Class<?> promoteTypes(Class<?> left, Class<?> right) {
        if (Double.class.equals(left) || Double.class.equals(right) || Double.TYPE.equals(left) || Double.TYPE.equals(right)) {
            return Double.class;
        }
        if (Float.class.equals(left) || Float.class.equals(right) || Float.TYPE.equals(left) || Float.TYPE.equals(right)) {
            return Float.class;
        }
        if (Long.class.equals(left) || Long.class.equals(right) || Long.TYPE.equals(left) || Long.TYPE.equals(right)) {
            return Long.class;
        }
        return Integer.class;
    }
}
