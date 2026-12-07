package decoding;

import org.junit.jupiter.api.Test;
import rec.Client;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code insert} writes every column of the row's table, in the mapper's order, with every value bound. Nothing is
 * executed here; see {@code Test_7130_Insert} for rows and generated keys.
 */
class Test_5090_Insert {

    @Test
    void everyColumnIsWrittenAndEveryValueBound() {
        var db = new CapturingDatabase();
        db.insert(new Client(7L, "Acme"));

        assertEquals("INSERT INTO Client (id, name) VALUES (?, ?)", db.insertSql());
        assertEquals(List.of(7L, "Acme"), db.insertParams(0));
    }

    @Test
    void aNullComponentIsBoundAsNull() {
        var db = new CapturingDatabase();
        db.insert(new Client(null, "Acme"));

        assertEquals(Arrays.asList(null, "Acme"), db.insertParams(0));
    }

    @Test
    void aBatchHasOneStatementAndOneSetOfValuesPerRow() {
        var db = new CapturingDatabase();
        var count = db.insertAll(List.of(new Client(1L, "a"), new Client(2L, "b")));

        assertEquals(2, count);
        assertEquals("INSERT INTO Client (id, name) VALUES (?, ?)", db.insertSql());
        assertEquals(List.of(1L, "a"), db.insertParams(0));
        assertEquals(List.of(2L, "b"), db.insertParams(1));
    }

    @Test
    void anEmptyBatchRunsNothing() {
        var db = new CapturingDatabase();

        assertEquals(0, db.insertAll(List.<Client>of()));
    }
}
