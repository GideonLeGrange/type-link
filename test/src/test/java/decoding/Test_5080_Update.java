package decoding;

import me.legrange.typelink.sql.parser.QueryParseException;
import org.junit.jupiter.api.Test;
import rec.Client;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code set}/{@code setExpr}/{@code update()}: the column is a method reference, the value a bound constant or an
 * expression decoded like a projection. Nothing is executed here; see {@code Test_7120_Update} for rows.
 */
class Test_5080_Update {

    @Test
    void aValueIsBoundAndTheColumnIsNotQualifiedOnTheLeft() {
        var db = new CapturingDatabase();
        db.from(Client.class).where(c -> c.id() == 7L).set(Client::name, "Acme").update();

        assertEquals("UPDATE Client SET name = ? WHERE Client.id = ?", db.updateSql());
        assertEquals(List.of("Acme", 7L), db.updateParams());
    }

    @Test
    void severalAssignmentsKeepTheirOrderAndComeBeforeTheWhereParameters() {
        var db = new CapturingDatabase();
        db.from(Client.class).where(c -> c.id() > 1L).set(Client::name, "x").set(Client::id, 9L).update();

        assertEquals("UPDATE Client SET name = ?, id = ? WHERE Client.id > ?", db.updateSql());
        assertEquals(List.of("x", 9L, 1L), db.updateParams());
    }

    @Test
    void anExpressionOverTheRowIsEvaluatedByTheDatabase() {
        var db = new CapturingDatabase();
        db.from(Client.class).where(c -> c.id() > 0L).setExpr(Client::id, c -> c.id() + 10L).update();

        assertEquals("UPDATE Client SET id = Client.id + ? WHERE Client.id > ?", db.updateSql());
        assertEquals(List.of(10L, 0L), db.updateParams());
    }

    @Test
    void aNullValueIsBoundAsNull() {
        var db = new CapturingDatabase();
        db.from(Client.class).where(c -> c.id() == 1L).set(Client::name, null).update();

        assertEquals("UPDATE Client SET name = ? WHERE Client.id = ?", db.updateSql());
        assertEquals(java.util.Arrays.asList(null, 1L), db.updateParams());
    }

    @Test
    void setAllHasNoWhere() {
        var db = new CapturingDatabase();
        db.from(Client.class).setAll(Client::name, "z").update();

        assertEquals("UPDATE Client SET name = ?", db.updateSql());
        assertEquals(List.of("z"), db.updateParams());
    }

    @Test
    void aSecondAssignmentToTheSameColumnIsRefused() {
        var db = new CapturingDatabase();
        var update = db.from(Client.class).where(c -> c.id() == 1L).set(Client::name, "a").set(Client::name, "b");

        var e = assertThrows(QueryParseException.class, update::update);
        assertEquals("Column name is assigned more than once", e.getMessage());
    }
}
