package decoding;

import me.legrange.typelink.sql.generator.Dialect;
import me.legrange.typelink.sql.generator.IdentifierQuoter;
import me.legrange.typelink.sql.generator.SqlGenerator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Java's {@code int} and {@code long} division truncates. SQL's {@code /} does too on H2 and PostgreSQL, but gives a
 * decimal on MariaDB and MySQL, so the dialect writes integer division there as {@code DIV}. A floating-point division
 * is {@code /} in every dialect. Integer {@code %} is {@code MOD(a, b)} everywhere.
 */
class Test_5120_IntegerDivisionAndModulo {

    record Numbers(long id, long big, int small, double real) {
    }

    private static String projection(CapturingDatabase db, Dialect dialect) {
        var sql = SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, dialect).sql();
        return sql.substring("SELECT ".length(), sql.indexOf(" FROM "));
    }

    @Test
    void longDivisionIsDivOnMariaDbAndSlashElsewhere() {
        var db = new CapturingDatabase();
        db.from(Numbers.class).list(n -> n.big() / n.id());

        assertEquals("Numbers.big DIV Numbers.id", projection(db, Dialect.MARIADB));
        assertEquals("Numbers.big / Numbers.id", projection(db, Dialect.POSTGRESQL));
        assertEquals("Numbers.big / Numbers.id", projection(db, Dialect.H2));
        assertEquals("Numbers.big / Numbers.id", projection(db, Dialect.DEFAULT));
    }

    @Test
    void intDivisionIsDivOnMariaDb() {
        var db = new CapturingDatabase();
        db.from(Numbers.class).list(n -> n.small() / 2);

        assertEquals("Numbers.small DIV ?", projection(db, Dialect.MARIADB));
    }

    @Test
    void floatingPointDivisionIsSlashEverywhere() {
        var db = new CapturingDatabase();
        db.from(Numbers.class).list(n -> n.real() / 2.0);

        assertEquals("Numbers.real / ?", projection(db, Dialect.MARIADB));
        assertEquals("Numbers.real / ?", projection(db, Dialect.POSTGRESQL));
    }

    @Test
    void divBindsLikeSlash() {
        var db = new CapturingDatabase();
        long from = 10;
        long bucket = 3;
        db.from(Numbers.class).list(n -> (n.big() - from) / bucket * n.id());

        assertEquals("(Numbers.big - ?) DIV ? * Numbers.id", projection(db, Dialect.MARIADB));
    }

    @Test
    void moduloIsModEverywhere() {
        var db = new CapturingDatabase();
        db.from(Numbers.class).list(n -> (n.big() - 1) % (n.id() + 2));

        assertEquals("MOD(Numbers.big - ?, Numbers.id + ?)", projection(db, Dialect.MARIADB));
        assertEquals("MOD(Numbers.big - ?, Numbers.id + ?)", projection(db, Dialect.POSTGRESQL));
    }

    @Test
    void intModuloInAPredicate() {
        var db = new CapturingDatabase();
        db.from(Numbers.class).where(n -> n.small() % 3 == 1).list();

        assertEquals(true, db.sql().endsWith(" WHERE MOD(Numbers.small, ?) = ?"), db.sql());
    }
}
