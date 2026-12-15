package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import me.legrange.typelink.Row2;
import me.legrange.typelink.Row3;
import me.legrange.typelink.Row4;
import org.junit.jupiter.api.TestTemplate;
import rec.Client;
import rec.Invoice;
import rec.Person;

import java.util.List;

import static me.legrange.typelink.Selects.count;
import static me.legrange.typelink.Selects.max;
import static me.legrange.typelink.Selects.min;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code list} and {@code aggregate} take four functions over a join of two or three tables, as they do over one
 * table and over four. Each result is checked against the same values read through the rows themselves.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_7230_FourColumnJoins extends DatabaseTest {

    private static List<Object> values(Row4<?, ?, ?, ?> row) {
        return java.util.Arrays.asList(row.v1(), row.v2(), row.v3(), row.v4());
    }

    @TestTemplate
    public void fourColumnsOfTwoTables(TestDatabase db) {
        var got = from(db, Invoice.class).join(Client.class, (i, c) -> i.clientId().equals(c.id()))
                .orderBy((i, _) -> i.id())
                .list((i, _) -> i.id(), (_, c) -> c.name(), (i, _) -> i.amount(), (i, _) -> i.paid());
        var want = from(db, Invoice.class).join(Client.class, (i, c) -> i.clientId().equals(c.id()))
                .orderBy((i, _) -> i.id())
                .list();
        assertThat(got).isNotEmpty();
        assertThat(got.stream().map(Test_7230_FourColumnJoins::values).toList()).isEqualTo(want.stream()
                .map((Row2<Invoice, Client> r) -> java.util.Arrays.<Object>asList(r.v1().id(), r.v2().name(), r.v1().amount(), r.v1().paid()))
                .toList());
    }

    @TestTemplate
    public void fourColumnsOfThreeTables(TestDatabase db) {
        var got = from(db, Invoice.class).join(Client.class, (i, c) -> i.clientId().equals(c.id()))
                .join(Person.class, (_, c, p) -> p.clientId().equals(c.id()))
                .orderBy((i, _, _) -> i.id()).thenBy((_, _, p) -> p.id())
                .list((i, _, _) -> i.id(), (_, c, _) -> c.name(), (_, _, p) -> p.name(), (_, _, p) -> p.age());
        var want = from(db, Invoice.class).join(Client.class, (i, c) -> i.clientId().equals(c.id()))
                .join(Person.class, (_, c, p) -> p.clientId().equals(c.id()))
                .orderBy((i, _, _) -> i.id()).thenBy((_, _, p) -> p.id())
                .list();
        assertThat(got).isNotEmpty();
        assertThat(got.stream().map(Test_7230_FourColumnJoins::values).toList()).isEqualTo(want.stream()
                .map((Row3<Invoice, Client, Person> r) -> java.util.Arrays.<Object>asList(r.v1().id(), r.v2().name(), r.v3().name(), r.v3().age()))
                .toList());
    }

    @TestTemplate
    public void anAggregateOfFourColumnsOfTwoTables(TestDatabase db) {
        var got = from(db, Invoice.class).join(Client.class, (i, c) -> i.clientId().equals(c.id()))
                .aggregate((i, _) -> min(i.id()), (i, _) -> max(i.id()), (_, c) -> max(c.id()), (i, _) -> count(i));
        var rows = from(db, Invoice.class).join(Client.class, (i, c) -> i.clientId().equals(c.id())).list();
        assertThat(values(got)).isEqualTo(List.<Object>of(
                rows.stream().mapToLong(r -> r.v1().id()).min().orElseThrow(),
                rows.stream().mapToLong(r -> r.v1().id()).max().orElseThrow(),
                rows.stream().mapToLong(r -> r.v2().id()).max().orElseThrow(),
                (long) rows.size()));
    }
}
