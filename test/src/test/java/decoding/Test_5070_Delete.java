package decoding;

import org.junit.jupiter.api.Test;
import rec.Client;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code delete()} reuses the decoding of a {@code where} chain, so the condition is written exactly as it would be in
 * a {@code SELECT}, values bound and not spliced in. Nothing is executed here; see {@code Test_7110_Delete} for rows.
 */
class Test_5070_Delete {

    @Test
    void aDeleteWithAConditionKeepsTheWhere() {
        var db = new CapturingDatabase();
        db.from(Client.class).where(c -> c.name().equals("Acme")).delete();

        assertEquals("DELETE FROM Client WHERE Client.name = ?", db.deleteSql());
        assertEquals(List.of("Acme"), db.deleteParams());
    }

    @Test
    void orIsFoldedAsItIsForASelect() {
        var db = new CapturingDatabase();
        db.from(Client.class).where(c -> c.name().equals("a")).or(c -> c.name().equals("b")).delete();

        assertEquals("DELETE FROM Client WHERE Client.name = ? OR Client.name = ?", db.deleteSql());
        assertEquals(List.of("a", "b"), db.deleteParams());
    }

    @Test
    void deleteAllHasNoWhere() {
        var db = new CapturingDatabase();
        db.from(Client.class).deleteAll();

        assertEquals("DELETE FROM Client", db.deleteSql());
        assertEquals(List.of(), db.deleteParams());
    }
}
