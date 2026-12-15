package me.legrange.typelink.sql.generator;

import me.legrange.typelink.sql.structure.*;
import me.legrange.typelink.sql.structure.SqlLikeOperator.Wildcard;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static java.lang.String.format;
import static me.legrange.typelink.sql.generator.SqlFragment.join;
import static me.legrange.typelink.sql.generator.SqlFragment.text;

/**
 * Turns a {@link SqlQuery} into an executable {@link SqlFragment}: SQL text with {@code ?}
 * placeholders and the ordered list of values to bind to them.
 *
 * <p>Every value that originates from application/user data (predicate constants, {@code IN} list
 * members, {@code LIKE} patterns, ...) is carried as a bound parameter rather than being written
 * into the SQL text, so the result is safe to run through a {@link java.sql.PreparedStatement}
 * without risking SQL injection. Only structural SQL (table/column names, keywords, and integer
 * {@code LIMIT}/{@code OFFSET} values, which cannot carry SQL syntax) is emitted as literal text.
 */
public final class SqlGenerator {

    private final IdentifierQuoter quoter;
    private final Dialect dialect;
    /** The zone whose wall-clock time an {@code Instant} is stored as; see {@link #epochTime}. */
    private final ZoneOffset instantZone;

    private SqlGenerator(IdentifierQuoter quoter, Dialect dialect, ZoneOffset instantZone) {
        this.quoter = quoter;
        this.dialect = dialect;
        this.instantZone = instantZone;
    }

    /** Generates SQL with identifiers exactly as the mapper reported them. */
    public static SqlFragment generate(SqlQuery query) {
        return generate(query, IdentifierQuoter.NONE);
    }

    /** Generates SQL with every table and column name passed through the quoter. */
    public static SqlFragment generate(SqlQuery query, IdentifierQuoter quoter) {
        return generate(query, quoter, Dialect.DEFAULT);
    }

    /** Generates SQL with every name passed through the quoter and the database-specific parts taken from the dialect. */
    public static SqlFragment generate(SqlQuery query, IdentifierQuoter quoter, Dialect dialect) {
        return generate(query, quoter, dialect, ZoneOffset.UTC);
    }

    /** As {@link #generate(SqlQuery, IdentifierQuoter, Dialect)}, for instants stored as wall-clock time in {@code instantZone}. */
    public static SqlFragment generate(SqlQuery query, IdentifierQuoter quoter, Dialect dialect, ZoneOffset instantZone) {
        return new SqlGenerator(quoter, dialect, instantZone).generateQuery(query);
    }

    /**
     * Generates a {@code DELETE}.
     *
     * <p>Columns in the {@code WHERE} stay qualified with the table name ({@code DELETE FROM Invoice WHERE
     * Invoice.paid = ?}), which H2, MariaDB and PostgreSQL all accept, and which keeps a correlated sub-query's
     * reference to the row being deleted working.
     */
    public static SqlFragment generateDelete(SqlDelete delete, IdentifierQuoter quoter, Dialect dialect) {
        return generateDelete(delete, quoter, dialect, ZoneOffset.UTC);
    }

    public static SqlFragment generateDelete(SqlDelete delete, IdentifierQuoter quoter, Dialect dialect,
                                             ZoneOffset instantZone) {
        var generator = new SqlGenerator(quoter, dialect, instantZone);
        return text("DELETE FROM " + quoter.quote(delete.table().name())).plus(generator.where(delete.where()));
    }

    /**
     * Generates an {@code INSERT} of one row: {@code INSERT INTO t (a, b) VALUES (?, ?)}. The column list is always
     * written, so the statement does not depend on the table's column order.
     */
    public static SqlFragment generateInsert(SqlInsert insert, IdentifierQuoter quoter, Dialect dialect) {
        return generateInsert(insert, quoter, dialect, ZoneOffset.UTC);
    }

    public static SqlFragment generateInsert(SqlInsert insert, IdentifierQuoter quoter, Dialect dialect,
                                             ZoneOffset instantZone) {
        var generator = new SqlGenerator(quoter, dialect, instantZone);
        var names = insert.assignments().stream().map(a -> quoter.quote(a.column().name())).collect(Collectors.joining(", "));
        var values = insert.assignments().stream().map(a -> generator.column(a.value())).toList();
        return text("INSERT INTO " + quoter.quote(insert.table().name()) + " (" + names + ") VALUES (")
                .plus(join(values, ", "))
                .plus(text(")"));
    }

    /**
     * Generates an {@code UPDATE}.
     *
     * <p>The column on the left of each {@code =} is written without the table name, because PostgreSQL refuses a
     * qualified one there and the others accept it either way. Everything on the right, and in the {@code WHERE},
     * stays qualified, so {@code SET total = Invoice.total * ?} reads the row's old value on every database. The
     * bound values of the {@code SET} come before those of the {@code WHERE}, as they appear in the text.
     */
    public static SqlFragment generateUpdate(SqlUpdate update, IdentifierQuoter quoter, Dialect dialect) {
        return generateUpdate(update, quoter, dialect, ZoneOffset.UTC);
    }

    public static SqlFragment generateUpdate(SqlUpdate update, IdentifierQuoter quoter, Dialect dialect,
                                             ZoneOffset instantZone) {
        var generator = new SqlGenerator(quoter, dialect, instantZone);
        var assignments = update.assignments().stream()
                .map(a -> text(quoter.quote(a.column().name()) + " = ").plus(generator.column(a.value())))
                .toList();
        return text("UPDATE " + quoter.quote(update.table().name()) + " SET ")
                .plus(join(assignments, ", "))
                .plus(generator.where(update.where()));
    }

    private SqlFragment generateQuery(SqlQuery query) {
        var aliases = aliases(query);
        return text("SELECT ")
                .plus(select(query.select(), aliases))
                .plus(from(query.from()))
                .plus(joins(query.joins()))
                .plus(where(query.where()))
                .plus(groupBy(query.groupBy(), aliases))
                .plus(having(query.having()))
                .plus(order(query.order(), aliases))
                .plus(limit(query.limit()));
    }

    /**
     * The selected columns that {@code GROUP BY} and {@code ORDER BY} name by an alias rather than repeat.
     *
     * <p>A grouped query may select only what it groups by, and a database decides that by comparing expressions.
     * Every value is bound, so {@code (t - ?) / ?} in the select list and in the {@code GROUP BY} are two expressions
     * with four parameters. H2 and MariaDB compare them by text and accept the query; PostgreSQL numbers parameters
     * ({@code $1} to {@code $4}) and refuses it, because they differ. Naming the select column ({@code AS tl_1}) and
     * grouping by the name is accepted by all three, so a grouped expression that equals a selected one and holds a
     * bound value is written that way. Everything else is written as before: repeating an expression without bound
     * values is fine everywhere. The alias must not be the name of a column of the query's tables, which a
     * {@code tl_} prefix and a number make unlikely.
     */
    private Map<SqlColumn, String> aliases(SqlQuery query) {
        var aliases = new HashMap<SqlColumn, String>();
        var selected = switch (query.select().columns()) {
            case SqlAll(List<SqlColumn> list) -> list;
            case SqlColumn single -> List.of(single);
        };
        for (var i = 0; i < selected.size(); i++) {
            var column = selected.get(i);
            if (query.groupBy().groupBy().contains(column) && hasBoundValue(column)) {
                aliases.putIfAbsent(column, quoter.quote("tl_" + (i + 1)));
            }
        }
        return aliases;
    }

    private static boolean hasBoundValue(SqlColumn column) {
        return switch (column) {
            case SqlConstant _ -> true;
            case SqlOperation operation -> hasBoundValue(operation.left()) || hasBoundValue(operation.right());
            case SqlFunction function -> hasBoundValue(function.parameter());
            case SqlConcat concat -> concat.parameters().stream().anyMatch(SqlGenerator::hasBoundValue);
            case SqlEpochTime epochTime -> hasBoundValue(epochTime.column());
            case SqlAll all -> all.columns().stream().anyMatch(SqlGenerator::hasBoundValue);
            case SqlTable _, SqlTableColumn _, SqlSubSelect _ -> false;
        };
    }

    private SqlFragment select(SqlSelect select, Map<SqlColumn, String> aliases) {
        var columns = aliases.isEmpty()
                ? column(select.columns())
                : switch (select.columns()) {
                    case SqlAll(List<SqlColumn> list) when !list.isEmpty() ->
                            join(list.stream().map(c -> aliased(c, aliases)).toList(), ", ");
                    case SqlColumn single -> aliased(single, aliases);
                };
        return (select.distinct() ? text("DISTINCT ") : SqlFragment.EMPTY).plus(columns);
    }

    private SqlFragment aliased(SqlColumn column, Map<SqlColumn, String> aliases) {
        var alias = aliases.get(column);
        return alias == null ? column(column) : column(column).plus(text(" AS " + alias));
    }

    /** The alias of an expression the select list names, or else the expression itself. */
    private SqlFragment named(SqlColumn column, Map<SqlColumn, String> aliases) {
        var alias = aliases.get(column);
        return alias == null ? column(column) : text(alias);
    }

    public SqlFragment column(SqlColumn select) {
        return switch (select) {
            case SqlFunction sqlFunction -> function(sqlFunction);
            case SqlOperation sqlOperation -> operation(sqlOperation);
            case SqlTable sqlTable -> table(sqlTable);
            case SqlTableColumn sqlTableColumn -> column(sqlTableColumn);
            case SqlAll(List<SqlColumn> list) -> switch (list.size()) {
                case 0 -> text("*");
                case 1 -> column(list.getFirst());
                default -> join(list.stream().map(this::column).toList(), ", ");
            };
            case SqlConstant sqlConstant -> sqlConstant(sqlConstant);
            case SqlSubSelect sqlSubSelect -> sqlSubSelect(sqlSubSelect);
            case SqlConcat sqlConcat -> sqlConcat(sqlConcat);
            case SqlEpochTime epochTime -> epochTime(epochTime);
        };
    }

    /**
     * The dialect's expression for an epoch count, around the operand. The dialect deals in text, but the operand is a
     * fragment that may carry bound values, so the dialect is handed a marker in its place and the text either side of
     * the marker is kept.
     *
     * <p>The dialect counts from the operand's wall-clock time as if it were UTC. The column holds the wall-clock time
     * in the instant zone, which is {@code offset} seconds ahead of UTC, so the offset is taken off the count. A zone
     * offset is a whole number of seconds, so this keeps the dialect's rounding down. It is written as a literal, like
     * a {@code LIMIT}: it is an integer of type-link's own, and a bound value would stop PostgreSQL seeing the
     * expression in a {@code GROUP BY} as the one in the select list.
     */
    private SqlFragment epochTime(SqlEpochTime epochTime) {
        var count = dialectEpochTime(epochTime);
        long offset = instantZone.getTotalSeconds();
        if (epochTime.unit() == SqlEpochTime.Unit.MILLISECONDS) {
            offset *= 1000;
        }
        if (offset == 0) {
            return count;
        }
        return text("(").plus(count).plus(text((offset > 0 ? " - " : " + ") + Math.abs(offset) + ")"));
    }

    private SqlFragment dialectEpochTime(SqlEpochTime epochTime) {
        var marker = "\u0000operand\u0000";
        var sql = dialect.epochTime(marker, epochTime.unit());
        var at = sql.indexOf(marker);
        if (at < 0 || sql.indexOf(marker, at + 1) >= 0) {
            throw new SqlGenerateException(format("%s must use the operand of epochTime exactly once. BUG!", dialect));
        }
        return text(sql.substring(0, at)).plus(column(epochTime.column())).plus(text(sql.substring(at + marker.length())));
    }

    private SqlFragment sqlSubSelect(SqlSubSelect subSelect) {
        return text("(").plus(generateQuery(subSelect.select())).plus(text(")"));
    }

    private SqlFragment sqlConcat(SqlConcat concat) {
        return join(concat.parameters().stream().map(this::column).toList(), ", ", "CONCAT(", ")");
    }

    private SqlFragment function(SqlFunction function) {
        return switch (function) {
            case SqlCount sqlCount -> count(sqlCount);
            case SqlSum sqlSum -> sum(sqlSum);
            case SqlAvg sqlAvg -> avg(sqlAvg);
            case SqlMin sqlMin -> min(sqlMin);
            case SqlMax sqlMax -> max(sqlMax);
        };
    }

    private SqlFragment count(SqlCount count) {
        return text("COUNT(")
                .plus(switch (count.parameter()) {
                    case SqlAll _, SqlTable _ -> text("*");
                    default -> column(count.parameter());
                })
                .plus(text(")"));
    }

    private SqlFragment sum(SqlSum sum) {
        return text("SUM(").plus(column(sum.parameter())).plus(text(")"));
    }

    private SqlFragment min(SqlMin min) {
        return text("MIN(").plus(column(min.parameter())).plus(text(")"));
    }

    private SqlFragment max(SqlMax max) {
        return text("MAX(").plus(column(max.parameter())).plus(text(")"));
    }

    private SqlFragment avg(SqlAvg avg) {
        return text("AVG(").plus(column(avg.parameter())).plus(text(")"));
    }

    /**
     * An arithmetic operation, bracketed so that SQL evaluates it the way Java did.
     *
     * <p>The tree already has Java's grouping in it: {@code (a - b) / c} is a division whose left operand is a
     * subtraction. Writing it out without brackets, as this once did, gave {@code a - b / c}, which SQL reads as
     * {@code a - (b / c)}: a group-by on a time bucket then put every row in a group of its own. Brackets go where SQL
     * would otherwise group differently: around a left operand that binds more loosely than the operator, and around a
     * right operand that binds as loosely or more loosely, because the operators associate to the left. That second
     * rule is what keeps {@code a - (b - c)} and {@code a * (b / c)} apart from {@code a - b - c} and {@code a * b / c},
     * which differ under integer division. A negation is written {@code -1 * x}, so {@code -(a - b)} is bracketed by the
     * same rule.
     */
    private SqlFragment operation(SqlOperation operation) {
        var symbol = switch (operation) {
            case SqlAdd _ -> "+";
            case SqlSubtract _ -> "-";
            case SqlMultiply _ -> "*";
            case SqlDivide divide -> divide.isIntegral() ? dialect.integerDivision() : "/";
            case SqlRemainder _ -> null;
        };
        if (symbol == null) {
            // MOD(a, b) is written as a function on every supported database, so its operands need no brackets
            return text("MOD(").plus(column(operation.left())).plus(text(", ")).plus(column(operation.right())).plus(text(")"));
        }
        var precedence = precedence(operation);
        return operand(operation.left(), precedence(operation.left()) < precedence)
                .plus(text(" " + symbol + " "))
                .plus(operand(operation.right(), precedence(operation.right()) <= precedence));
    }

    private SqlFragment operand(SqlColumn operand, boolean bracket) {
        return bracket ? text("(").plus(column(operand)).plus(text(")")) : column(operand);
    }

    /** How tightly an operand binds: higher binds tighter. Anything that is not an infix operation is atomic. */
    private static int precedence(SqlColumn column) {
        return switch (column) {
            case SqlAdd _, SqlSubtract _ -> 1;
            case SqlMultiply _, SqlDivide _ -> 2;
            default -> 3;
        };
    }

    private SqlFragment sqlPart(SqlPart part) {
        return switch (part) {
            case SqlTableColumn sqlColumn -> column(sqlColumn);
            case SqlValue sqlValue -> sqlValue(sqlValue);
            case SqlClause sqlClause -> clause(sqlClause);
            case SqlColumn sqlSelect -> column(sqlSelect);
        };
    }

    private SqlFragment sqlValue(SqlValue sqlValue) {
        return switch (sqlValue) {
            case SqlConstant sqlConstant -> sqlConstant(sqlConstant);
            case SqlList sqlList -> sqlList(sqlList);
        };
    }

    private SqlFragment sqlList(SqlList list) {
        return join(list.values().stream().map(this::sqlConstant).toList(), ", ", "(", ")");
    }

    private SqlFragment sqlConstant(SqlConstant sqlConstant) {
        return sqlConstant.value() == null ? SqlFragment.param(null) : value(sqlConstant.value());
    }

    /**
     * Binds a literal value as a parameter rather than splicing it into the SQL text. Enum constants
     * are bound by name (as they would be compared/stored), and a bare {@link Collection} constant
     * (e.g. a {@code List} field captured by a {@code .contains(...)} check) is expanded into a
     * parenthesised, individually-bound list, mirroring how {@link SqlList} is rendered. The set of
     * types accepted here matches what the query side has always supported.
     */
    private SqlFragment value(Object value) {
        return switch (value) {
            case Integer _, Long _, Double _, Float _, Boolean _, String _, LocalDate _, LocalDateTime _, Date _, Instant _ ->
                    SqlFragment.param(value);
            case Short _, Byte _, BigDecimal _, LocalTime _ -> SqlFragment.param(value);
            // drivers disagree about BigInteger; a DECIMAL column takes a BigDecimal everywhere
            case BigInteger bigInteger -> SqlFragment.param(new BigDecimal(bigInteger));
            case Character c -> SqlFragment.param(String.valueOf(c));
            case Enum<?> e -> SqlFragment.param(e.name());
            case Collection<?> ls -> join(ls.stream().map(this::value).toList(), ", ", "(", ")");
            default ->
                    throw new SqlGenerateException(format("Unexpected value of type %s. BUG!", value.getClass().getSimpleName()));
        };
    }

    /**
     * A table's columns, each written out by name in the order the mapper lists them.
     *
     * <p>{@code Table.*} would leave the order to the database, and readers find a column by its
     * position in the select list. Naming them is also what lets two queries select the same
     * shape, which a {@code UNION} needs of its arms.
     */
    private SqlFragment table(SqlTable table) {
        if (table.columns().isEmpty()) {
            return text(quoter.quote(table.table().name()) + ".*");
        }
        return join(table.columns().stream().map(this::column).toList(), ", ");
    }

    private SqlFragment column(SqlTableColumn column) {
        return text(quoter.quote(column.tableName()) + "." + quoter.quote(column.name()));
    }

    private SqlFragment from(SqlFrom from) {
        return text(" FROM " + from.tables().stream().map(ref -> quoter.quote(ref.name())).collect(Collectors.joining(", ")));
    }

    private SqlFragment joins(SqlJoin sqlJoin) {
        var result = SqlFragment.EMPTY;
        for (var j : sqlJoin.joins()) {
            result = result
                    .plus(text(switch (j) {
                        case SqlFullOuterJoin _ -> {
                            if (!dialect.supportsFullOuterJoin()) {
                                throw new SqlGenerateException("This database does not support FULL OUTER JOIN");
                            }
                            yield " FULL OUTER";
                        }
                        case SqlInnerJoin _ -> " INNER";
                        case SqlLeftOuterJoin _ -> " LEFT OUTER";
                        case SqlRightOuterJoin _ -> " RIGHT OUTER";
                    } + " JOIN " + quoter.quote(j.table().name()) + " ON "))
                    .plus(clause(j.on()));
        }
        return result;
    }

    private SqlFragment clause(SqlClause clause) {
        return switch (clause) {
            case SqlLogicalOperator sqlLogicalOperator -> logicalOperator(sqlLogicalOperator);
            case SqlNot not -> not(not);
            case SqlNull sqlNull -> sqlNull(sqlNull);
            case SqlRelationalOperator sqlOp -> relationalOperator(sqlOp);
            case SqlSubSelect sqlSubSelect -> text("(").plus(generateQuery(sqlSubSelect.select())).plus(text(")"));
        };
    }

    private SqlFragment not(SqlNot not) {
        return text("NOT ").plus(clause(not.clause()));
    }

    private SqlFragment sqlNull(SqlNull sqlNull) {
        return switch (sqlNull) {
            case SqlIsNotNull(SqlTableColumn column) -> column(column).plus(text(" IS NOT NULL"));
            case SqlIsNull(SqlTableColumn column) -> column(column).plus(text(" IS NULL"));
            case SqlNull _ -> text("");
        };
    }

    private SqlFragment relationalOperator(SqlRelationalOperator operator) {
        return switch (operator) {
            case SqlLikeOperator sqlLikeOperator -> sqlLikeOperator(sqlLikeOperator);
            case SqlSetOperator sqlSetOperator -> sqlSetOperator(sqlSetOperator);
            case SqlSimpleOperator sqlSimpleOperator -> sqlSimpleOperator(sqlSimpleOperator);
        };
    }

    private SqlFragment sqlLikeOperator(SqlLikeOperator operator) {
        return sqlPart(operator.left())
                .plus(text(" " + switch (operator) {
                    case SqlLike _ -> "LIKE ";
                    case SqlNotLike _ -> "NOT LIKE ";
                }))
                .plus(operator.right() instanceof SqlConstant sqlConstant
                        ? likeConstant(operator.wildcard(), sqlConstant)
                        : sqlPart(operator.right()));
    }

    private SqlFragment likeConstant(Wildcard wildcard, SqlConstant constant) {
        if (!(constant.value() instanceof String s)) {
            return sqlConstant(constant);
        }
        return SqlFragment.param(switch (wildcard) {
            case LEFT -> "%" + s;
            case RIGHT -> s + "%";
            case BOTH -> "%" + s + "%";
        });
    }

    private SqlFragment sqlSetOperator(SqlSetOperator operator) {
        if (isEmptySet(operator.right())) {
            // "IN ()" is a syntax error in most databases: nothing is in an empty set, everything is not in it
            return text(operator instanceof SqlInSet ? "1 = 0" : "1 = 1");
        }
        return sqlPart(operator.left())
                .plus(text(" " + switch (operator) {
                    case SqlInSet _ -> " IN ";
                    case SqlNotInSet _ -> "NOT IN ";
                }))
                .plus(sqlPart(operator.right()));
    }

    private static boolean isEmptySet(Object right) {
        return switch (right) {
            case SqlList list -> list.values().isEmpty();
            case SqlConstant constant -> constant.value() instanceof Collection<?> values && values.isEmpty();
            default -> false;
        };
    }

    private SqlFragment sqlSimpleOperator(SqlSimpleOperator operator) {
        return sqlPart(operator.left())
                .plus(text(" " + switch (operator) {
                    case SqlEq _ -> "=";
                    case SqlGe _ -> ">=";
                    case SqlGt _ -> ">";
                    case SqlLe _ -> "<=";
                    case SqlLt _ -> "<";
                    case SqlNeq _ -> "<>";
                } + " "))
                .plus(sqlPart(operator.right()));
    }

    private SqlFragment nest(SqlLogicalOperator parent, SqlClause clause) {
        if (mustNest(parent, clause)) {
            return text("(").plus(clause(clause)).plus(text(")"));
        }
        return clause(clause);
    }

    private static boolean mustNest(SqlLogicalOperator op, SqlClause clause) {
        return (op instanceof SqlAnd && clause instanceof SqlOr) || (op instanceof SqlOr && clause instanceof SqlAnd);
    }

    private SqlFragment logicalOperator(SqlLogicalOperator operator) {
        return switch (operator) {
            case SqlAnd and -> nest(and, and.left()).plus(text(" AND ")).plus(nest(and, and.right()));
            case SqlOr or -> nest(or, or.left()).plus(text(" OR ")).plus(nest(or, or.right()));
        };
    }

    private SqlFragment where(SqlWhere where) {
        return where.clauses().isEmpty()
                ? text("")
                : text(" WHERE ").plus(join(where.clauses().stream().map(this::clause).toList(), " AND "));
    }

    private SqlFragment groupBy(SqlGroupBy groupBy, Map<SqlColumn, String> aliases) {
        return groupBy.groupBy().isEmpty()
                ? text("")
                : text(" GROUP BY ").plus(join(groupBy.groupBy().stream().map(c -> named(c, aliases)).toList(), ", "));
    }

    private SqlFragment having(SqlHaving having) {
        return having.clause().isEmpty()
                ? text("")
                : text(" HAVING ").plus(join(having.clause().stream().map(this::clause).toList(), " AND "));
    }

    private SqlFragment order(SqlOrder order, Map<SqlColumn, String> aliases) {
        return order.order().isEmpty()
                ? text("")
                : text(" ORDER BY ").plus(join(order.order().stream()
                        .map(clause -> named(clause.column(), aliases).plus(text(clause.reverse() ? " DESC" : "")))
                        .toList(), ", "));
    }

    /**
     * {@code LIMIT}/{@code OFFSET} values are always {@code int}s supplied directly as Java method
     * arguments (see {@code Limit1.limit(int, int)} and friends) — they cannot carry SQL syntax, so
     * they're safe to emit as literal text without going through a bound parameter.
     */
    private SqlFragment limit(SqlLimit limit) {
        return switch (limit) {
            case SqlLimited limited -> text(dialect.limit(limited.limit(), limited.offset()));
            case SqlNotLimited _ -> text("");
        };
    }
}
