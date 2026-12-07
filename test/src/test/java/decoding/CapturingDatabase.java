package decoding;

import me.legrange.typelink.Database;
import me.legrange.typelink.TableMapper;
import me.legrange.typelink.sql.generator.Dialect;
import me.legrange.typelink.sql.generator.IdentifierQuoter;
import me.legrange.typelink.sql.generator.SqlGenerator;
import me.legrange.typelink.sql.structure.SqlDelete;
import me.legrange.typelink.sql.structure.SqlInsert;
import me.legrange.typelink.sql.structure.SqlQuery;
import me.legrange.typelink.sql.structure.SqlUpdate;

import java.util.List;

/**
 * A {@link Database} that executes nothing and remembers the query it was handed.
 *
 * <p>The decoding tests in this package are about what the lambda decoder makes of a predicate,
 * not about what a database does with the result, so they assert on generated SQL and bind
 * parameters instead of on rows. That keeps them fast and free of any database dependency -
 * unlike the tests under {@code database}, nothing here needs a container or an H2 instance.
 *
 * <p>Build a query against this as normal and call {@link #sql()} or {@link #params()}:
 *
 * {@snippet :
 * var db = new CapturingDatabase();
 * db.from(Invoice.class).where(i -> i.paid()).list();
 * assertEquals("SELECT Invoice.* FROM Invoice WHERE Invoice.paid = ?", db.sql());
 * }
 */
final class CapturingDatabase extends Database<Record> {

    private SqlQuery captured;
    private SqlDelete deleted;
    private SqlUpdate updated;
    private List<SqlInsert> inserted;

    CapturingDatabase() {
        this(TableMapper.RECORD_MAPPER);
    }

    /** For tests that need a mapper of their own - one that renames a table, say. */
    CapturingDatabase(TableMapper<Record> mapper) {
        super(mapper);
    }

    @Override
    protected List<List<?>> query(SqlQuery query) {
        this.captured = query;
        return List.of();
    }

    @Override
    protected int executeDelete(SqlDelete delete) {
        this.deleted = delete;
        return 0;
    }

    @Override
    protected int executeUpdate(SqlUpdate update) {
        this.updated = update;
        return 0;
    }

    @Override
    protected int executeInsert(List<SqlInsert> inserts) {
        this.inserted = inserts;
        return inserts.size();
    }

    /** The {@code INSERT} generated for the first row of the insert most recently run against this database. */
    String insertSql() {
        return SqlGenerator.generateInsert(inserted().getFirst(), IdentifierQuoter.NONE, Dialect.DEFAULT).sql();
    }

    /** The bind parameters of the {@code INSERT} for row {@code index} of the most recent insert, in order. */
    List<Object> insertParams(int index) {
        return SqlGenerator.generateInsert(inserted().get(index), IdentifierQuoter.NONE, Dialect.DEFAULT).params();
    }

    private List<SqlInsert> inserted() {
        if (inserted == null) {
            throw new IllegalStateException("No insert was run against this database");
        }
        return inserted;
    }

    /** The {@code DELETE} generated for the delete most recently run against this database. */
    String deleteSql() {
        return SqlGenerator.generateDelete(deleted(), IdentifierQuoter.NONE, Dialect.DEFAULT).sql();
    }

    /** The bind parameters of that {@code DELETE}, in order. */
    List<Object> deleteParams() {
        return SqlGenerator.generateDelete(deleted(), IdentifierQuoter.NONE, Dialect.DEFAULT).params();
    }

    /** The {@code UPDATE} generated for the update most recently run against this database. */
    String updateSql() {
        return SqlGenerator.generateUpdate(updated(), IdentifierQuoter.NONE, Dialect.DEFAULT).sql();
    }

    /** The bind parameters of that {@code UPDATE}, in order: those of the {@code SET} first, then the {@code WHERE}. */
    List<Object> updateParams() {
        return SqlGenerator.generateUpdate(updated(), IdentifierQuoter.NONE, Dialect.DEFAULT).params();
    }

    private SqlDelete deleted() {
        if (deleted == null) {
            throw new IllegalStateException("No delete was run against this database");
        }
        return deleted;
    }

    private SqlUpdate updated() {
        if (updated == null) {
            throw new IllegalStateException("No update was run against this database");
        }
        return updated;
    }

    /** The SQL generated for the query most recently built against this database. */
    String sql() {
        return SqlGenerator.generate(requireCaptured()).sql();
    }

    /** The bind parameters generated for that query, in order. */
    List<Object> params() {
        return SqlGenerator.generate(requireCaptured()).params();
    }

    /** The query most recently built against this database, unrendered. */
    SqlQuery captured() {
        return requireCaptured();
    }

    private SqlQuery requireCaptured() {
        if (captured == null) {
            throw new IllegalStateException("No query was built against this database");
        }
        return captured;
    }
}
