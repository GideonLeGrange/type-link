package me.legrange.typelink;

/**
 * The only implementations of {@link Row1} to {@link Row4}. Being records, they get {@code equals}, {@code hashCode}
 * and {@code toString} from their values, position by position, so that two rows with the same values are equal and
 * hash alike. They are package-private, because a sealed interface in an unnamed module must have its implementations
 * in its own package; rows are created through {@code Row2.of(...)} and its siblings.
 */
final class RowValues {

    private RowValues() {
    }

    private static IndexOutOfBoundsException noColumn(int column, int count) {
        return new IndexOutOfBoundsException("Column " + column + " of a row with " + count + " columns");
    }

    record Values1<V1>(V1 v1) implements Row1<V1> {
        @Override
        public Object get(int column) {
            return switch (column) {
                case 0 -> v1;
                default -> throw noColumn(column, 1);
            };
        }

        @Override
        public int columCount() {
            return 1;
        }
    }

    record Values2<V1, V2>(V1 v1, V2 v2) implements Row2<V1, V2> {
        @Override
        public Object get(int column) {
            return switch (column) {
                case 0 -> v1;
                case 1 -> v2;
                default -> throw noColumn(column, 2);
            };
        }

        @Override
        public int columCount() {
            return 2;
        }
    }

    record Values3<V1, V2, V3>(V1 v1, V2 v2, V3 v3) implements Row3<V1, V2, V3> {
        @Override
        public Object get(int column) {
            return switch (column) {
                case 0 -> v1;
                case 1 -> v2;
                case 2 -> v3;
                default -> throw noColumn(column, 3);
            };
        }

        @Override
        public int columCount() {
            return 3;
        }
    }

    record Values4<V1, V2, V3, V4>(V1 v1, V2 v2, V3 v3, V4 v4) implements Row4<V1, V2, V3, V4> {
        @Override
        public Object get(int column) {
            return switch (column) {
                case 0 -> v1;
                case 1 -> v2;
                case 2 -> v3;
                case 3 -> v4;
                default -> throw noColumn(column, 4);
            };
        }

        @Override
        public int columCount() {
            return 4;
        }
    }
}
