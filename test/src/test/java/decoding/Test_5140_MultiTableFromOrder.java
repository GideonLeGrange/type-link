package decoding;

import org.junit.jupiter.api.Test;
import rec.Client;
import rec.Invoice;
import rec.Meeting;
import rec.Person;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A whole-row select lists the tables in the order the query names them, so that {@code v1()} of the row is the first
 * table. A FROM of several tables listed them reversed ({@code SELECT Client..., Invoice... FROM Invoice, Client}),
 * because collecting the tables reversed the types inside one FROM along with the chain (issue #6).
 */
class Test_5140_MultiTableFromOrder {

    /** The table of each selected column, in order, without repeats. */
    private static List<String> tablesSelected(CapturingDatabase db) {
        var sql = db.sql();
        var columns = sql.substring("SELECT ".length(), sql.indexOf(" FROM "));
        return Arrays.stream(columns.split(", "))
                .map(column -> column.substring(0, column.indexOf('.')))
                .distinct()
                .toList();
    }

    @Test
    void twoTables() {
        var db = new CapturingDatabase();
        db.from(Invoice.class, Client.class).list();
        assertEquals(List.of("Invoice", "Client"), tablesSelected(db));
    }

    @Test
    void threeTables() {
        var db = new CapturingDatabase();
        db.from(Invoice.class, Client.class, Person.class).where((i, c, p) -> i.clientId().equals(c.id())).list();
        assertEquals(List.of("Invoice", "Client", "Person"), tablesSelected(db));
    }

    @Test
    void fourTables() {
        var db = new CapturingDatabase();
        db.from(Invoice.class, Client.class, Person.class, Meeting.class).list();
        assertEquals(List.of("Invoice", "Client", "Person", "Meeting"), tablesSelected(db));
    }

    @Test
    void aJoinAfterSeveralTables() {
        var db = new CapturingDatabase();
        db.from(Invoice.class, Client.class).join(Person.class, (_, c, p) -> p.clientId().equals(c.id())).list();
        assertEquals(List.of("Invoice", "Client", "Person"), tablesSelected(db));
    }

    @Test
    void aJoinChain() {
        var db = new CapturingDatabase();
        db.from(Invoice.class).join(Client.class, (i, c) -> i.clientId().equals(c.id())).list();
        assertEquals(List.of("Invoice", "Client"), tablesSelected(db));
    }
}
