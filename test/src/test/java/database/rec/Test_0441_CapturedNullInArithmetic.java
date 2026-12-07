package database.rec;

import database.testing.DatabaseTest;
import database.testing.TestDatabase;
import org.junit.jupiter.api.TestTemplate;
import rec.Person;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A captured variable that is {@code null} in arithmetic is a {@code NULL} parameter, so the operation is {@code NULL}
 * in the database, as it is for a {@code null} in a comparison. Java would throw a NullPointerException evaluating the
 * same lambda; the query follows SQL. Reading it back used to fail, because the type of the result was worked out from
 * the {@code null} itself.
 *
 * <p>A computed number is read as a number, and a {@code NULL} reads as zero, as it does for every computed value.
 */
@SuppressWarnings("NewClassNamingConvention")
public final class Test_0441_CapturedNullInArithmetic extends DatabaseTest {

    @TestTemplate
    public void aNullOnTheRightIsReadBack(TestDatabase db) {
        Long nothing = null;
        var rows = from(db, Person.class).orderBy(Person::id).list(p -> p.id() * nothing);
        assertThat(rows).hasSize(from(db, Person.class).list().size()).containsOnly(0L);
    }

    @TestTemplate
    public void aNullOnTheLeftIsReadBack(TestDatabase db) {
        Long nothing = null;
        var rows = from(db, Person.class).orderBy(Person::id).list(p -> nothing * p.id());
        assertThat(rows).hasSize(from(db, Person.class).list().size()).containsOnly(0L);
    }

    @TestTemplate
    public void theResultKeepsTheTypeOfTheOtherOperand(TestDatabase db) {
        Integer nothing = null;
        var rows = from(db, Person.class).orderBy(Person::id).list(p -> p.age() + nothing);
        assertThat(rows).hasSize(from(db, Person.class).list().size()).containsOnly(0);
    }

    @TestTemplate
    public void aNullInAPredicateMatchesNothing(TestDatabase db) {
        Long nothing = null;
        assertThat(from(db, Person.class).where(p -> p.id() * nothing > 3L).list()).isEmpty();
    }
}
