package decoding;

import me.legrange.typelink.sql.generator.Dialect;
import me.legrange.typelink.sql.generator.IdentifierQuoter;
import me.legrange.typelink.sql.generator.SqlGenerateException;
import me.legrange.typelink.sql.generator.SqlGenerator;
import org.junit.jupiter.api.Test;
import rec.Client;
import rec.Invoice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The places where generated SQL depends on the database come from a {@link Dialect}. The default dialect writes what
 * type-link wrote before dialects existed, so no existing query changes. A dialect only has to override what its
 * database does differently.
 */
class Test_5060_Dialect {

    /** The SQL standard's way of limiting, as SQL Server, Oracle 12c and PostgreSQL accept it. */
    private static final Dialect FETCH_FIRST = new Dialect() {
        @Override
        public String limit(int limit, int offset) {
            return " OFFSET " + offset + " ROWS FETCH FIRST " + limit + " ROWS ONLY";
        }
    };

    private static final Dialect NO_FULL_JOIN = new Dialect() {
        @Override
        public boolean supportsFullOuterJoin() {
            return false;
        }
    };

    @Test
    void theDefaultDialectWritesLimitAndOffset() {
        var db = new CapturingDatabase();
        db.from(Client.class).orderBy(Client::id).limit(5, 10).list();

        assertEquals(
                SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE).sql(),
                SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, Dialect.DEFAULT).sql());
        assertTrue(SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE).sql().endsWith(" LIMIT 5 OFFSET 10"));
    }

    @Test
    void aDialectCanWriteTheLimitDifferently() {
        var db = new CapturingDatabase();
        db.from(Client.class).orderBy(Client::id).limit(5, 10).list();

        assertTrue(SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, FETCH_FIRST).sql()
                .endsWith(" ORDER BY Client.id OFFSET 10 ROWS FETCH FIRST 5 ROWS ONLY"));
    }

    @Test
    void aQueryWithoutLimitIsTheSameInEveryDialect() {
        var db = new CapturingDatabase();
        db.from(Client.class).where(c -> c.name().equals("x")).list();

        assertEquals(
                SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE).sql(),
                SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, FETCH_FIRST).sql());
    }

    @Test
    void aFullJoinIsRefusedWhenTheDialectHasNone() {
        var db = new CapturingDatabase();
        db.from(Invoice.class).fullJoin(Client.class, (i, c) -> i.clientId().equals(c.id())).list();

        assertTrue(SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE).sql().contains(" FULL OUTER JOIN "));
        var e = assertThrows(SqlGenerateException.class,
                () -> SqlGenerator.generate(db.captured(), IdentifierQuoter.NONE, NO_FULL_JOIN));
        assertEquals("This database does not support FULL OUTER JOIN", e.getMessage());
    }
}
