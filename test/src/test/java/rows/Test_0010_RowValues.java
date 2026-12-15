package rows;

import me.legrange.typelink.Row;
import me.legrange.typelink.Row1;
import me.legrange.typelink.Row2;
import me.legrange.typelink.Row3;
import me.legrange.typelink.Row4;
import me.legrange.typelink.sql.unpack.Rows;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Rows are values: equal when their values are equal position by position, with equal hash codes then, and unequal
 * otherwise. Rows used to be proxies whose {@code equals} compared a row with itself, so any two rows were equal and
 * every test that compared rows checked only how many there were; their {@code hashCode} threw. See issue #5.
 */
class Test_0010_RowValues {

    @Test
    void rowsWithTheSameValuesAreEqualAndHashAlike() {
        assertThat(Row2.of(1L, "a")).isEqualTo(Row2.of(1L, "a"));
        assertThat(Row2.of(1L, "a").hashCode()).isEqualTo(Row2.of(1L, "a").hashCode());
        assertThat(Row4.of(1, null, 2.5, "x")).isEqualTo(Row4.of(1, null, 2.5, "x"));
    }

    @Test
    void rowsWithDifferentValuesAreNotEqual() {
        assertThat(Row2.of(1L, "a")).isNotEqualTo(Row2.of(1L, "b"));
        assertThat(Row3.of(1, 2, 3)).isNotEqualTo(Row3.of(1, 2, null));
    }

    @Test
    void theOrderOfTheValuesCounts() {
        // a row of reversed tables must not pass for the right one
        assertThat(Row2.of("a", "b")).isNotEqualTo(Row2.of("b", "a"));
    }

    @Test
    void rowsOfDifferentSizesAreNotEqual() {
        assertThat((Object) Row2.of(1, 2)).isNotEqualTo(Row3.of(1, 2, 3));
        assertThat((Object) Row1.of(1)).isNotEqualTo(Row2.of(1, null));
    }

    @Test
    void aRowIsNotEqualToNullOrToSomethingElse() {
        assertThat(Row2.of(1, 2).equals(null)).isFalse();
        assertThat(Row2.of(1, 2).equals(List.of(1, 2))).isFalse();
    }

    @Test
    void rowsWorkInHashedCollections() {
        Set<Row> set = new HashSet<>(List.of(Row2.of(1, "a"), Row2.of(1, "a"), Row2.of(2, "a")));
        assertThat(set).hasSize(2).contains(Row2.of(2, "a"));
    }

    @Test
    void theRowsTheLibraryMakesAreTheSameValues() {
        Row made = Rows.makeRow(Arrays.asList(1L, null, "x"));
        assertThat(made).isEqualTo(Row3.of(1L, null, "x"));
        assertThat(made.columCount()).isEqualTo(3);
        assertThat(made.get(1)).isNull();
        assertThatThrownBy(() -> made.get(3)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void aRowSaysWhatItHoldsIncludingNulls() {
        assertThat(Row3.of(1, null, 3).toString()).contains("1").contains("null").contains("3");
    }
}
