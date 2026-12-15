package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import org.junit.jupiter.api.TestTemplate;
import rec.Client;
import rec.Invoice;
import rec.Meeting;
import rec.Person;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The rows of a whole-row select over several tables hold the tables in the order the query names them, read back
 * from the database. A FROM of several tables gave them reversed, so {@code v1()} of a {@code from(Invoice, Client)}
 * row was a {@code Client} (issue #6). Each value is read as its declared type, which threw before.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_4310_MultiTableRowOrder extends DatabaseTest {

    @TestTemplate
    public void twoTables(TestDatabase db) {
        var rows = from(db, Invoice.class, Client.class).where((i, c) -> i.clientId().equals(c.id())).list();
        assertThat(rows).isNotEmpty().allSatisfy(row -> {
            Invoice invoice = row.v1();
            Client client = row.v2();
            assertThat(invoice.clientId()).isEqualTo(client.id());
        });
    }

    @TestTemplate
    public void threeTables(TestDatabase db) {
        var rows = from(db, Invoice.class, Client.class, Person.class)
                .where((i, c, p) -> i.clientId().equals(c.id()) && p.clientId().equals(c.id()))
                .list();
        assertThat(rows).isNotEmpty().allSatisfy(row -> {
            Invoice invoice = row.v1();
            Client client = row.v2();
            Person person = row.v3();
            assertThat(invoice.clientId()).isEqualTo(client.id()).isEqualTo(person.clientId());
        });
    }

    @TestTemplate
    public void fourTables(TestDatabase db) {
        var rows = from(db, Invoice.class, Client.class, Person.class, Meeting.class)
                .where((i, c, p, m) -> i.clientId().equals(c.id()) && p.clientId().equals(c.id()) && m.id().equals(c.id()))
                .list();
        assertThat(rows).isNotEmpty().allSatisfy(row -> {
            Invoice invoice = row.v1();
            Client client = row.v2();
            Person person = row.v3();
            Meeting meeting = row.v4();
            assertThat(invoice.clientId()).isEqualTo(client.id()).isEqualTo(person.clientId()).isEqualTo(meeting.id());
        });
    }

    @TestTemplate
    public void aJoinAfterSeveralTables(TestDatabase db) {
        var rows = from(db, Invoice.class, Client.class)
                .join(Person.class, (_, c, p) -> p.clientId().equals(c.id()))
                .where((i, c, _) -> i.clientId().equals(c.id()))
                .list();
        assertThat(rows).isNotEmpty().allSatisfy(row -> {
            Invoice invoice = row.v1();
            Client client = row.v2();
            Person person = row.v3();
            assertThat(invoice.clientId()).isEqualTo(client.id()).isEqualTo(person.clientId());
        });
    }
}
