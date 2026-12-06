package decoding;

import me.legrange.typelink.QueryPredicate1;
import me.legrange.typelink.TableMapper;
import me.legrange.typelink.sql.parser.QueryParseException;
import me.legrange.typelink.sql.parser.QueryParser;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which side of a set test is the column.
 *
 * <p>{@code a.contains(b)} can mean the column is on either side - a list of values holding a
 * column, or a column holding a value - so the builder tries one and, failing that, the other.
 * It did so by swapping the operands and calling itself, which has no end when neither side is a
 * column: it swaps back and forth until the stack runs out.
 *
 * <p>That was reachable. An accessor declared on an interface the types share was not recognised as
 * a column until the check began asking about the table as well as the method, and a rule that
 * governs many types reaches members exactly that way - so a perfectly ordinary ownership test
 * ended in {@code StackOverflowError} rather than SQL. The recognition is fixed, and the recursion
 * behind it is what these tests are about: the same query shape with nothing column-like on either
 * side still has nowhere to go, and should say so.
 */
class Test_6010_SetOperands {

    public interface HasSale {
        int saleKey();
    }

    public record Invoice(int objKey, int saleKey, int amount) implements HasSale {
    }

    public record Sale(int saleKey, int clientId) {
    }

    public enum Kind {INVOICE, CREDIT_NOTE}

    public record Document(int objKey, Kind kind) {
    }

    private static final TableMapper<Record> BY_TYPE = new InterfaceMapper<>(Record.class);

    /** The column on the left, holding what a sub-select returns. */
    @Test
    void aColumnInWhatASubSelectReturns() {
        var db = new CapturingDatabase();

        db.from(Invoice.class)
                .where((QueryPredicate1<Invoice>) i -> db.from(Sale.class)
                        .where(s -> s.clientId() == 42)
                        .list(Sale::saleKey)
                        .contains(i.saleKey()))
                .list();

        assertEquals("SELECT Invoice.objKey, Invoice.saleKey, Invoice.amount FROM Invoice WHERE Invoice.saleKey  IN"
                + " (SELECT Sale.saleKey FROM Sale WHERE Sale.clientId = ?)", db.sql());
    }

    /** The same, reached through an interface - the shape that used to overflow the stack. */
    @Test
    void aColumnReachedThroughAnInterface() {
        var db = new CapturingDatabase(BY_TYPE);

        var clause = QueryParser.parsePredicate(soldTo(db, 42), Invoice.class, BY_TYPE);

        assertInstanceOf(me.legrange.typelink.sql.structure.SqlInSet.class, clause);
    }

    private static <T extends HasSale> QueryPredicate1<T> soldTo(CapturingDatabase db, int clientId) {
        return row -> db.from(Sale.class)
                .where(s -> s.clientId() == clientId)
                .list(Sale::saleKey)
                .contains(row.saleKey());
    }

    /** A column on the right instead: the sides are tried both ways round. */
    @Test
    void aColumnOnTheRight() {
        var db = new CapturingDatabase();
        var keys = List.of(1, 2, 3);

        db.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> keys.contains(i.saleKey())).list();

        assertEquals("SELECT Invoice.objKey, Invoice.saleKey, Invoice.amount FROM Invoice WHERE Invoice.saleKey  IN (?, ?, ?)", db.sql());
    }

    /** Neither side a column: nowhere to go, and it has to say so rather than run out of stack. */
    @Test
    void neitherSideAColumnIsRefused() {
        var db = new CapturingDatabase();
        var keys = List.of(1, 2, 3);
        var wanted = 2;

        var thrown = assertThrows(QueryParseException.class,
                () -> db.from(Invoice.class)
                        .where((QueryPredicate1<Invoice>) _ -> keys.contains(wanted))
                        .list());

        assertTrue(thrown.getMessage().contains("neither side"), "expected a message naming the problem, got: " + thrown.getMessage());
    }

    /** {@code map.containsKey(column)}: the column in the map's keys, as {@code map.keySet().contains(column)} is. */
    @Test
    void aColumnInTheKeysOfAMap() {
        var db = new CapturingDatabase();
        var bySale = new LinkedHashMap<Integer, String>();
        bySale.put(1, "a");
        bySale.put(2, "b");

        db.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> bySale.containsKey(i.saleKey())).list();

        assertEquals("SELECT Invoice.objKey, Invoice.saleKey, Invoice.amount FROM Invoice WHERE Invoice.saleKey  IN (?, ?)", db.sql());
        assertEquals(List.of(1, 2), db.params());
    }

    /** {@code containsKey} reads the same as {@code keySet().contains}, which already worked. */
    @Test
    void containsKeyIsTheSameAsKeySetContains() {
        var bySale = Map.of(1, "a", 2, "b", 3, "c");

        var viaContainsKey = new CapturingDatabase();
        viaContainsKey.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> bySale.containsKey(i.saleKey())).list();
        var viaKeySet = new CapturingDatabase();
        viaKeySet.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> bySale.keySet().contains(i.saleKey())).list();

        assertEquals(viaKeySet.sql(), viaContainsKey.sql());
        assertEquals(viaKeySet.params(), viaContainsKey.params());
    }

    /** Negated: the column not among the map's keys. */
    @Test
    void aColumnNotInTheKeysOfAMap() {
        var bySale = Map.of(1, "a");

        var viaContainsKey = new CapturingDatabase();
        viaContainsKey.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> !bySale.containsKey(i.saleKey())).list();
        var viaKeySet = new CapturingDatabase();
        viaKeySet.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> !bySale.keySet().contains(i.saleKey())).list();

        assertTrue(viaContainsKey.sql().contains("NOT IN"), "expected NOT IN, got: " + viaContainsKey.sql());
        assertEquals(viaKeySet.sql(), viaContainsKey.sql());
        assertEquals(viaKeySet.params(), viaContainsKey.params());
    }

    /** An empty map holds no keys: nothing matches, and the SQL must not be the invalid {@code IN ()}. */
    @Test
    void anEmptyMapMatchesNothing() {
        Map<Integer, String> none = Map.of();

        var viaContainsKey = new CapturingDatabase();
        viaContainsKey.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> none.containsKey(i.saleKey())).list();
        var viaKeySet = new CapturingDatabase();
        viaKeySet.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> none.keySet().contains(i.saleKey())).list();

        assertFalse(viaContainsKey.sql().contains("IN ()"), "an empty IN list is invalid SQL: " + viaContainsKey.sql());
        assertEquals(viaKeySet.sql(), viaContainsKey.sql());
    }

    /** A map's keys are bound as a list's elements are: an enum by its name. */
    @Test
    void enumKeysOfAMapAreBoundByName() {
        var db = new CapturingDatabase();
        var byKind = new EnumMap<Kind, String>(Kind.class);
        byKind.put(Kind.CREDIT_NOTE, "c");

        db.from(Document.class).where((QueryPredicate1<Document>) d -> byKind.containsKey(d.kind())).list();

        assertEquals("SELECT Document.objKey, Document.kind FROM Document WHERE Document.kind  IN (?)", db.sql());
        assertEquals(List.of("CREDIT_NOTE"), db.params());
    }

    /** {@code containsKey} with nothing column-like on either side is refused like {@code contains}, not recursed on. */
    @Test
    void containsKeyWithNeitherSideAColumnIsRefused() {
        var db = new CapturingDatabase();
        var bySale = Map.of(1, "a");
        var wanted = 1;

        var thrown = assertThrows(QueryParseException.class,
                () -> db.from(Invoice.class)
                        .where((QueryPredicate1<Invoice>) _ -> bySale.containsKey(wanted))
                        .list());

        assertTrue(thrown.getMessage().contains("neither side"), "expected a message naming the problem, got: " + thrown.getMessage());
    }

    /**
     * A null map fails the query rather than producing SQL. What it fails with is not settled: today the reflective
     * call to {@code keySet()} lets an {@link IllegalArgumentException} through.
     */
    @Test
    void aNullMapFailsTheQuery() {
        var db = new CapturingDatabase();
        Map<Integer, String> bySale = null;

        assertThrows(RuntimeException.class,
                () -> db.from(Invoice.class)
                        .where((QueryPredicate1<Invoice>) i -> bySale.containsKey(i.saleKey()))
                        .list());
    }

    /** {@code map.values().contains(column)}: the column among the map's values, which may repeat. */
    @Test
    void aColumnInTheValuesOfAMap() {
        var db = new CapturingDatabase();
        var saleByInvoice = new LinkedHashMap<String, Integer>();
        saleByInvoice.put("first", 10);
        saleByInvoice.put("second", 20);
        saleByInvoice.put("third", 10);

        db.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> saleByInvoice.values().contains(i.saleKey())).list();

        assertEquals("SELECT Invoice.objKey, Invoice.saleKey, Invoice.amount FROM Invoice WHERE Invoice.saleKey  IN (?, ?, ?)", db.sql());
        assertEquals(List.of(10, 20, 10), db.params());
    }

    /** {@code map.containsValue(column)}: the column among the map's values, as {@code map.values().contains(column)} is. */
    @Test
    void aColumnAmongTheValuesOfAMap() {
        var db = new CapturingDatabase();
        var saleByInvoice = new LinkedHashMap<String, Integer>();
        saleByInvoice.put("first", 10);
        saleByInvoice.put("second", 20);

        db.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> saleByInvoice.containsValue(i.saleKey())).list();

        assertEquals("SELECT Invoice.objKey, Invoice.saleKey, Invoice.amount FROM Invoice WHERE Invoice.saleKey  IN (?, ?)", db.sql());
        assertEquals(List.of(10, 20), db.params());
    }

    /** {@code containsValue} reads the same as {@code values().contains}, negated or not. */
    @Test
    void containsValueIsTheSameAsValuesContains() {
        var saleByInvoice = Map.of("first", 10, "second", 20, "third", 10);

        var viaContainsValue = new CapturingDatabase();
        viaContainsValue.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> saleByInvoice.containsValue(i.saleKey())).list();
        var viaValues = new CapturingDatabase();
        viaValues.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> saleByInvoice.values().contains(i.saleKey())).list();
        assertEquals(viaValues.sql(), viaContainsValue.sql());
        assertEquals(viaValues.params(), viaContainsValue.params());

        var notViaContainsValue = new CapturingDatabase();
        notViaContainsValue.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> !saleByInvoice.containsValue(i.saleKey())).list();
        var notViaValues = new CapturingDatabase();
        notViaValues.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> !saleByInvoice.values().contains(i.saleKey())).list();
        assertTrue(notViaContainsValue.sql().contains("NOT IN"), "expected NOT IN, got: " + notViaContainsValue.sql());
        assertEquals(notViaValues.sql(), notViaContainsValue.sql());
        assertEquals(notViaValues.params(), notViaContainsValue.params());
    }

    /** An empty map holds no values: nothing matches, without the invalid {@code IN ()}. */
    @Test
    void anEmptyMapHasNoValueToMatch() {
        Map<String, Integer> none = Map.of();

        var viaContainsValue = new CapturingDatabase();
        viaContainsValue.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> none.containsValue(i.saleKey())).list();
        var viaValues = new CapturingDatabase();
        viaValues.from(Invoice.class).where((QueryPredicate1<Invoice>) i -> none.values().contains(i.saleKey())).list();

        assertFalse(viaContainsValue.sql().contains("IN ()"), "an empty IN list is invalid SQL: " + viaContainsValue.sql());
        assertEquals(viaValues.sql(), viaContainsValue.sql());
    }
}
