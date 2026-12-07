package decoding;

import org.junit.jupiter.api.Test;
import rec.Client;
import rec.Person;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A variable a lambda captured can be an operand of arithmetic: {@code c.id() * bump} multiplies by its value, bound as
 * a parameter. A comparison against a captured variable always worked; arithmetic did not, because it resolved its
 * operands through a path that took every argument of the lambda for a table row. This holds in every place a value
 * lambda is used: a projection, a predicate, an ordering and an assignment.
 */
class Test_5100_CapturedInArithmetic {

    @Test
    void inAProjection() {
        var db = new CapturingDatabase();
        var bump = 5L;
        db.from(Client.class).list(c -> c.id() * bump);

        assertEquals("SELECT Client.id * ? FROM Client", db.sql());
        assertEquals(List.of(5L), db.params());
    }

    @Test
    void inAPredicate() {
        var db = new CapturingDatabase();
        var bump = 5L;
        db.from(Client.class).where(c -> c.id() * bump > 3L).list();

        assertTrue(db.sql().endsWith(" FROM Client WHERE Client.id * ? > ?"), db.sql());
        assertEquals(List.of(5L, 3L), db.params());
    }

    @Test
    void inAnOrdering() {
        var db = new CapturingDatabase();
        var bump = 5L;
        db.from(Client.class).orderBy(c -> c.id() * bump).list();

        assertTrue(db.sql().endsWith(" FROM Client ORDER BY Client.id * ?"), db.sql());
        assertEquals(List.of(5L), db.params());
    }

    @Test
    void inAnAssignment() {
        var db = new CapturingDatabase();
        var bump = 5L;
        db.from(Client.class).where(c -> c.id() > 0L).setExpr(Client::id, c -> c.id() * bump).update();

        assertEquals("UPDATE Client SET id = Client.id * ? WHERE Client.id > ?", db.updateSql());
        assertEquals(List.of(5L, 0L), db.updateParams());
    }

    @Test
    void aCapturedStringIsConcatenated() {
        var db = new CapturingDatabase();
        var suffix = "!";
        db.from(Client.class).where(c -> c.id() > 0L).setExpr(Client::name, c -> c.name() + suffix).update();

        assertEquals("UPDATE Client SET name = CONCAT(Client.name, ?) WHERE Client.id > ?", db.updateSql());
        assertEquals(List.of("!", 0L), db.updateParams());
    }

    @Test
    void severalCapturedValuesKeepTheirOrder() {
        var db = new CapturingDatabase();
        var factor = 3L;
        var offset = 7L;
        db.from(Client.class).list(c -> c.id() * factor + offset);

        assertEquals("SELECT Client.id * ? + ? FROM Client", db.sql());
        assertEquals(List.of(3L, 7L), db.params());
    }

    @Test
    void aCapturedValueNextToAColumnOfAnotherTypeStillBindsByPosition() {
        var db = new CapturingDatabase();
        var factor = 2;
        db.from(Person.class).list(p -> p.age() * factor);

        assertEquals("SELECT Person.age * ? FROM Person", db.sql());
        assertEquals(List.of(2), db.params());
    }

    @Test
    void aCapturedValueAcrossAWideCaptureIsReadFromItsPosition() {
        var db = new CapturingDatabase();
        // a long takes two JVM slots; the value after it must still be found by position in the parameter list
        var wide = 4L;
        var narrow = 6L;
        db.from(Client.class).list(c -> c.id() * wide + narrow);

        assertEquals(List.of(4L, 6L), db.params());
    }

    @Test
    void insideASubQueryTheEnclosingLambdasValueIsRead() {
        var db = new CapturingDatabase();
        var factor = 2L;
        db.from(Client.class)
                .where(c -> db.from(Person.class).where(p -> p.clientId() * factor == c.id()).count() > 0L)
                .list();

        assertTrue(db.sql().contains("Person.clientId * ? = Client.id"), db.sql());
        assertTrue(db.params().contains(2L), db.params().toString());
    }
}
