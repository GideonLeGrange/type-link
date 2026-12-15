package me.legrange.typelink;

import me.legrange.typelink.Selector.Type;

public final class Selects {
    private Selects() {
    }

    /*
     * The value forms of sum, min and max - sum(r.amount()) inside a lambda - are markers the decoder recognises by name.
     * They were declared as <N extends Number> N min(N), and a type variable accepts a lambda as readily as a number, so
     * min(r -> r.amount()) was ambiguous between this and min(SelectFunction1). One overload per boxed number type keeps
     * the result typed, and none of them can take a lambda. The Number overload is for any other Number, and is what
     * code compiled against 2.0 calls: it has the same erasure as the generic method it replaces.
     */
    public static Integer sum(Integer number) {
        return number;
    }

    public static Long sum(Long number) {
        return number;
    }

    public static Double sum(Double number) {
        return number;
    }

    public static Float sum(Float number) {
        return number;
    }

    public static Short sum(Short number) {
        return number;
    }

    public static Byte sum(Byte number) {
        return number;
    }

    public static java.math.BigDecimal sum(java.math.BigDecimal number) {
        return number;
    }

    public static java.math.BigInteger sum(java.math.BigInteger number) {
        return number;
    }

    public static Number sum(Number number) {
        return number;
    }

    public static Integer min(Integer number) {
        return number;
    }

    public static Long min(Long number) {
        return number;
    }

    public static Double min(Double number) {
        return number;
    }

    public static Float min(Float number) {
        return number;
    }

    public static Short min(Short number) {
        return number;
    }

    public static Byte min(Byte number) {
        return number;
    }

    public static java.math.BigDecimal min(java.math.BigDecimal number) {
        return number;
    }

    public static java.math.BigInteger min(java.math.BigInteger number) {
        return number;
    }

    public static Number min(Number number) {
        return number;
    }

    public static Integer max(Integer number) {
        return number;
    }

    public static Long max(Long number) {
        return number;
    }

    public static Double max(Double number) {
        return number;
    }

    public static Float max(Float number) {
        return number;
    }

    public static Short max(Short number) {
        return number;
    }

    public static Byte max(Byte number) {
        return number;
    }

    public static java.math.BigDecimal max(java.math.BigDecimal number) {
        return number;
    }

    public static java.math.BigInteger max(java.math.BigInteger number) {
        return number;
    }

    public static Number max(Number number) {
        return number;
    }

    public static Double avg(Number number) {
        return number == null ? null : number.doubleValue();
    }

    public static <T1> SelectFunction1<T1, Long> count() {
        return new Select1<>(Type.COUNT_ROWS, Long.class, null);
    }

    public static <T> Long count(T data) {
        return count().apply(data);
    }

    public static <T1> SelectFunction1<T1, Long> count(SelectFunction1<T1, ?> function) {
        return new Select1<>(Type.COUNT_COLUMN, Long.class, function);
    }

    public static <T1, T2> SelectFunction2<T1, T2, Long> count(SelectFunction2<T1, T2, ?> function) {
        return new Select2<>(Type.COUNT_COLUMN, Long.class, function);
    }

    public static <T1, T2, T3> SelectFunction3<T1, T2, T3, Long> count(SelectFunction3<T1, T2, T3, ?> function) {
        return new  Select3<>(Type.COUNT_COLUMN, Long.class, function);
    }

    public static <T1, N extends Number> SelectFunction1<T1, N> sum(SelectFunction1<T1, N> function) {
        return new Select1<>(Type.SUM_COLUMN, function);
    }

    public static <T1, T2, N extends Number> SelectFunction2<T1, T2, N> sum(SelectFunction2<T1, T2, N> function) {
        return new Select2<>(Type.SUM_COLUMN, function);
    }

    public static <T1, T2, T3, N extends Number> SelectFunction3<T1, T2, T3, N> sum(SelectFunction3<T1, T2, T3, N> function) {
        return new Select3<>(Type.SUM_COLUMN, function);
    }

    public static <T1, N extends Number> SelectFunction1<T1, N> min(SelectFunction1<T1, N> function) {
        return new Select1<>(Type.MIN_COLUMN, function);
    }

    public static <T1, T2, N extends Number> SelectFunction2<T1, T2, N> min(SelectFunction2<T1, T2, N> function) {
        return new Select2<>(Type.MIN_COLUMN, function);
    }

    public static <T1, T2, T3, N extends Number> SelectFunction3<T1, T2, T3, N> min(SelectFunction3<T1, T2, T3, N> function) {
        return new Select3<>(Type.MIN_COLUMN, function);
    }

    public static <T1, N extends Number> SelectFunction1<T1, N> max(SelectFunction1<T1, N> function) {
        return new Select1<>(Type.MAX_COLUMN, function);
    }

    public static <T1, T2, N extends Number> SelectFunction2<T1, T2, N> max(SelectFunction2<T1, T2, N> function) {
        return new Select2<>(Type.MAX_COLUMN, function);
    }

    public static <T1, T2, T3, N extends Number> SelectFunction3<T1, T2, T3, N> max(SelectFunction3<T1, T2, T3, N> function) {
        return new Select3<>(Type.MAX_COLUMN, function);
    }

    public static <T1, N extends Number> SelectFunction1<T1, Double> avg(SelectFunction1<T1, N> function) {
        return new Select1<>(Type.AVG_COLUMN, Double.class, function);
    }

    public static <T1, T2, N extends Number> SelectFunction2<T1, T2, Double> avg(SelectFunction2<T1, T2, N> function) {
        return new Select2<>(Type.AVG_COLUMN, Double.class, function);
    }

    public static <T1, T2, T3, N extends Number> SelectFunction3<T1, T2, T3, Double> avg(SelectFunction3<T1, T2, T3, N> function) {
        return new Select3<>(Type.AVG_COLUMN, Double.class, function);
    }

    public static <T1, T2, T3, T4> SelectFunction4<T1, T2, T3, T4, Long> count(SelectFunction4<T1, T2, T3, T4, ?> function) {
        return new  Select4<>(Type.COUNT_COLUMN, Long.class, function);
    }

    public static <T1, T2, T3, T4, N extends Number> SelectFunction4<T1, T2, T3, T4, N> sum(SelectFunction4<T1, T2, T3, T4, N> function) {
        return new Select4<>(Type.SUM_COLUMN, function);
    }

    public static <T1, T2, T3, T4, N extends Number> SelectFunction4<T1, T2, T3, T4, N> min(SelectFunction4<T1, T2, T3, T4, N> function) {
        return new Select4<>(Type.MIN_COLUMN, function);
    }

    public static <T1, T2, T3, T4, N extends Number> SelectFunction4<T1, T2, T3, T4, N> max(SelectFunction4<T1, T2, T3, T4, N> function) {
        return new Select4<>(Type.MAX_COLUMN, function);
    }

    public static <T1, T2, T3, T4, N extends Number> SelectFunction4<T1, T2, T3, T4, Double> avg(SelectFunction4<T1, T2, T3, T4, N> function) {
        return new Select4<>(Type.AVG_COLUMN, Double.class, function);
    }
}
