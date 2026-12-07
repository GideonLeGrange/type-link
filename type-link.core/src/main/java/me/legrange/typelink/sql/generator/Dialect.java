package me.legrange.typelink.sql.generator;

import static java.lang.String.format;

/**
 * The places where the SQL that {@link SqlGenerator} writes differs between databases. Everything that is not here is
 * written the same way for every database, on the assumption that it is portable enough.
 *
 * <p>Each method has a default, and the defaults together are what type-link has always emitted: {@code LIMIT n OFFSET m}
 * and {@code FULL OUTER JOIN}. That form runs on H2, MariaDB and PostgreSQL. A dialect overrides only what its database
 * does differently. The set of methods is kept deliberately small: a method is added when a real database needs it, not
 * in advance. {@code CONCAT(...)} is not in the set because every supported database has it, whereas the standard
 * {@code ||} operator is read as logical OR by MySQL and MariaDB.
 *
 * <p>The value written by {@link #limit} is spliced into the SQL as literal text, so an implementation must build it
 * from the two {@code int}s only.
 */
public interface Dialect {

    /** What type-link emitted before dialects existed. */
    Dialect DEFAULT = new Dialect() {
    };

    /**
     * The text appended to a query that has a {@code limit} call, including the leading space.
     *
     * @param limit  the maximum number of rows
     * @param offset the number of rows to skip, 0 when the caller gave none
     */
    default String limit(int limit, int offset) {
        return format(" LIMIT %d OFFSET %d", limit, offset);
    }

    /**
     * Whether the database has {@code FULL OUTER JOIN}. When it does not, {@code fullJoin} fails with a
     * {@link SqlGenerateException} saying so, instead of sending SQL the database rejects.
     */
    default boolean supportsFullOuterJoin() {
        return true;
    }
}
