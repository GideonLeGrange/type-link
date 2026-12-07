package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import org.junit.jupiter.api.TestTemplate;
import rec.Person;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Arithmetic on a captured variable, on every database: the value is bound as a parameter, and each database has to
 * accept a bound parameter as an operand next to a column.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_0440_CapturedArithmetic extends DatabaseTest {

    @TestTemplate
    public void inAPredicate(TestDatabase db) throws SQLException {
        var factor = 2;
        testListOfRecord(db, "SELECT * FROM Person WHERE age * 2 > 40",
                from(db, Person.class).where(p -> p.age() * factor > 40).list(), Person.class);
    }

    @TestTemplate
    public void inAProjection(TestDatabase db) {
        var offset = 7;
        var want = from(db, Person.class).orderBy(Person::id).list().stream().map(p -> p.age() + offset).toList();
        var have = from(db, Person.class).orderBy(Person::id).list(p -> p.age() + offset);
        assertThat(want).isNotEmpty();
        assertThat(have).isEqualTo(want);
    }

    @TestTemplate
    public void inAnOrdering(TestDatabase db) {
        var factor = 3;
        var want = from(db, Person.class).list().stream().map(Person::age).sorted().toList();
        var have = from(db, Person.class).orderBy(p -> p.age() * factor).list(Person::age);
        assertThat(have).isEqualTo(want);
    }
}
