# type-link — context for AI assistants

Read this instead of re-reading the repo. Paths are relative to the repo root. Symbols are named rather than line
numbers, so grep for them.

## What it is

Type-safe SQL for Java: query predicates and projections are ordinary **serializable lambdas**. At run time the
library reads each lambda's **bytecode** (JDK `java.lang.classfile` API) and turns it into SQL. On the `v2` branch it
also writes: single-table `INSERT`, `UPDATE` and `DELETE`, inside an optional transaction (see "Writes and
transactions" under Public API).

```java
db.from(Invoice.class)
  .join(Client.class, (i, c) -> i.clientId().equals(c.id()))
  .where((i, c) -> i.dueDate().isBefore(today) && c.name().equals("Acme Corp"))
  .orderBy(Invoice::dueDate)
  .list();
```

- **Java 25** (`maven.compiler.source/target` 25, not `release`). It uses preview-free JDK 25 features: the ClassFile
  API, `_` unnamed variables, record patterns, and sealed hierarchies everywhere.
- Maven multi-module, groupId `me.legrange.typelink`, version in root `pom.xml` (currently 2.2.0). Apache 2.0.

| module | contents |
|---|---|
| `type-link.core` | the library. No runtime dependencies. |
| `type-link.plugins` | Maven plugin, goal `validate-queries` (`ValidateQueries.java`, a single class) |
| `type-link.json` | `Json.toJson(SqlQuery)` / `Json.fromJson(String)` via Gson; serialises the intermediate `SqlQuery` model |
| `test` | the whole test suite (not published). Core has no tests of its own. |

## Build and test

- To build and run all tests on H2: `mvn clean verify`.
- `TEST_DATABASES=all mvn clean verify` adds the MariaDB and PostgreSQL Testcontainers, so it needs Docker. Set
  `TEST_DATABASES` to `H2`, `MariaDB` or `PostgreSQL` to run on one database. The selection happens in
  `test/.../database/testing/DatabaseInvocationContextProvider`.
- `mvn -P no-debug-info clean verify` compiles without `LocalVariableTable`. **`clean` is required.** Without it,
  Maven reuses the debug-bearing classes and the profile tests nothing. CI (`.github/workflows/build.yml`) runs both
  the normal and `no-debug-info` builds.
- To release: `mvn -P release deploy`. It is GPG-signed and staged on the Central Portal with `autoPublish=false`.
- As of 2.2.0 (2026-12), the suite has 967 tests and all pass on H2. With `TEST_DATABASES=all` it has 2429 (H2,
  MariaDB 10.5, PostgreSQL 16), and one fails on MariaDB: `Test_4100_SubQueryGaps.testSubQueryWithLimitInWhere`,
  because MariaDB does not support `LIMIT` inside an `IN` sub-query. It failed in 2.0 as well.
- Time zones: every test connection's session is put in Tokyo time (`connectionInitSql` in `InMemoryDatabase` and
  `TestContainerDatabase`), a zone that is neither UTC nor any JVM zone the suite runs in, so nothing may depend on the
  session's zone. Run with `-DargLine=-Duser.timezone=America/New_York` (or `Africa/Johannesburg`) to vary the JVM's;
  the suite passes in UTC and both, on all three databases. CI has a job for New York (H2 only).
- `-P no-debug-info` also passes (967 tests, 2 skipped). A local variable declared inside a lambda body has no slot
  entry without a `LocalVariableTable`, so `BytecodeParser.local` makes one on the first store; before that,
  `Test_6040_LocalVariablesInLambdaBody` threw a `NullPointerException` there, on `main` too.

## Public API (package `me.legrange.typelink`)

- **Construction:**
  `DatabaseBuilder.of(Record.class).connection(Supplier<Connection>).mapper(TableMapper).[identifiers(IdentifierMode)|quoteIdentifiers()].build()`
  returns a `SqlDatabase`.
  - `connection` takes a `java.util.function.Supplier`, so `dataSource::getConnection` does **not** compile (it
    throws `SQLException`). Wrap it in a lambda that rethrows.
- **Mappers** (`TableMapper<O>`):
  - `TableMapper.RECORD_MAPPER` is for records. The `RecordMapper` class itself is **package-private**. Table name
    is `getSimpleName()`; columns are the record components.
  - `new BeanMapper<>(Base.class)` is for JavaBeans (`getFoo`/`isFoo` gives column `foo`; needs a no-arg constructor
    and setters).
  - A custom `TableMapper` is the intended extension point. Override the `(Class<?> type, Method)` overloads of
    `isColumn`/`columnName` when one inherited accessor maps to a different column per table.
- **The fluent chain is arity-typed**: `From1..4`, `Where1..4`, `Join2..4`, `OrderBy1..4`, `GroupBy1..4`,
  `Having1..4`, `Limit1..4`, `Distinct1..4`, `And1..4`, `Or1..4`, `Row1..4`, `QueryPredicate1..4`,
  `SelectFunction1..4`, `Select1..4`. Each sealed interface (`Where2`) has an implementing link class (`WhereLink2`)
  that extends `Link2`, which holds the actual method bodies.
  - **These ~140 files are hand-written; there is no generator.** A public API change usually has to be repeated
    across all four arities, in both `LinkN` and the relevant sealed interfaces.
- **Terminal operations**:
  - `list()` returns rows, or `RowN<T1..TN>` for multiple tables.
  - `list(f1[, f2[, f3[, f4]]])` returns projections, as `V1` or `Row2`/`Row3`/`Row4`, at every arity (four functions
    on arities 1-3 since 2.1). `aggregate(...)` likewise takes up to four.
  - Aggregates: `sum/min/max/avg/count()/count(f)/aggregate(...)`. They run SQL and return the first row.
- **Clauses**: `where`, `and`, `or`, `join/leftJoin/rightJoin/fullJoin`, `groupBy` (up to 3 at once),
  `having`, `orderBy/orderByDescending/thenBy/thenByDescending`, `limit(n[, offset])`, `distinct()`.
- Inside `having`/`list` lambdas, use the static helpers in `Selects` (`sum(x)`, `count(row)`, `avg(x)`…). They are
  markers the decoder recognises **by name** (`Static.selects`), not real computations. The value forms of
  `sum`/`min`/`max` are one overload per boxed number type plus `Number xxx(Number)` (the erasure of 2.0's generic
  `<N extends Number> N min(N)`, kept for binary compatibility). A generic value form would make `min(r -> r.x())`
  ambiguous with the `SelectFunctionN` form again.
- **Sub-queries**: write `db.from(...)...` inside a lambda. The decoder sees calls on a `Database`/`Clause` and
  rebuilds the chain (`SubQueryParser.buildChain`, which matches by method name). Correlated references to the outer
  row work.
- `QueryParser.parsePredicate(QueryPredicate1, Class, TableMapper)` compiles a single predicate to a `SqlClause`.
  External callers (ObjDB) use it for row-level rules.
- **Writes and transactions** (arity 1 only, since multi-table `UPDATE`/`DELETE` is dialect-specific):
  - `db.transaction(tx -> ...)` and `db.transaction(Isolation, tx -> ...)` run the work on one pinned connection:
    commit when it returns, roll back and rethrow the same exception when it throws. A nested `tx.transaction(...)`
    joins the running one. If a nested call fails and the caller swallows the exception, the transaction is doomed:
    later queries throw `QueryException` and the outermost call rolls back and throws instead of committing (the same
    rule as ObjDB's `SqlApi.inTransaction`). The `tx` handed to the work refuses to run once the transaction has ended.
    The work is a `Function`, so there is no `Consumer` overload (expression lambdas would be ambiguous).
  - `where(...).delete()` (also after `and`/`or`) returns the row count. `from(X).deleteAll()` is the only way to
    delete without a condition; it exists only on `From1`, so a forgotten `where` does not compile.
  - `where(...).set(Invoice::status, "PAID").setExpr(Invoice::total, i -> i.total() * 2).update()` returns the row
    count. `set` binds a plain value (`null` sets `NULL`); `setExpr` decodes a lambda over the row. `From1.setAll` /
    `setAllExpr` update every row. `Update1` has no way back to `list()`. A column assigned twice is refused.
  - `db.insert(row)`, `db.insertAll(rows)` (one JDBC batch) and `db.insertWithKey(row, Invoice::id)`, which leaves
    the column out, reads it back through JDBC generated keys and returns that key (typed `K` from the method reference), not a
    row, so it needs no `TableMapper.assemble`. One generated column per insert.
  - Outside `transaction()` every write runs in a transaction of its own, so it is committed whatever auto-commit
    state the supplier's connections arrive in. Inside one it joins and is rolled back with it.
  - A row is read by `TableMapper.disassemble(object)`, the inverse of `assemble`. `RecordMapper` and `BeanMapper`
    implement it; it defaults to throwing `UnsupportedOperationException`, so a custom mapper (ObjDB's, the tests'
    `OptionalMapper`) cannot insert until it implements it.
- Exceptions:
  - `QueryException` wraps `SQLException`.
  - `QueryParseException`, `SqlGenerateException` and `UnpackException` cover parse, generate and unpack failures.
  - `lambda.DecoderException` covers decode failures; its subclasses are `BytecodeParseException` and
    `ClassDecodingException`.

## Pipeline (how a query becomes rows)

1. **Chain construction is eager.** Each `Link` constructor decodes its lambda immediately (`Link(Link, Serializable)`
   calls `LambdaParser.parse` and then `LambdaValues.resolve`). A decode error is thrown at `.where(...)`, not at
   `.list()`. The chain is a singly-linked list via `Link.left()`.
2. **Decoding** (`lambda/parser/`):
   - `ClassUtil.toSerializedLambda` produces a `SerializedLambda`, and `ClassUtil.findCodeModel` finds the class.
   - Class bytes are parsed once per `Class`. They are cached in a `ClassValue`, so classes reloaded by Quarkus dev
     mode are re-read. Lambdas themselves are never cached.
   - `BytecodeParser.parseBytecode` simulates the JVM stack and produces a `ByteCodeModel` (`Return` | `Branch`).
   - `BytecodeParser.resolve` and `BranchParser` fold branches into an `Expression` tree.
   - The output is a `lambda/structure/Value` tree: `Argument`, `Constant`, `MethodCall`, `Eq/Gt/...`,
     `And/Or/Not`, `Add/...`, `InSet`, `StartsWith`, `Concat`, `Sum/Count`, and so on.
   - Argument types come from the method descriptor, **not** `LocalVariableTable`. This must stay true; see the
     `no-debug-info` profile and `Test_5010`.
   - A nested lambda (sub-query) is decoded inline with the enclosing frame's captured values. Only the outermost
     lambda is serialized.
3. **Method references**: `LambdaParser` wraps `Type::m` as a `MethodReference` whose body is decoded lazily
   (`Memoized`). `LambdaValues.resolve` then decides: if the mapper says `m` is a column, it becomes `row.m()`;
   otherwise the method's **body** is decoded and inlined. A helper method *called* inside a lambda body is **not**
   followed.
4. **Recognised Java methods** are whitelisted in `lambda/lookup/Virtual.java` (instance methods) and `Static.java`:
   - String: `equals`, `startsWith`, `endsWith`, `contains`. These become `LIKE` with `%` added; the value is bound,
     and `%`/`_` in it are not escaped.
   - `LocalDate`/`LocalDateTime`/`LocalTime`/`Instant`: `isAfter`, `isBefore`, `equals`. `Date`: `before`, `after`,
     `equals`.
   - `Instant.getEpochSecond()`/`toEpochMilli()` become `EpochTime` -> `SqlEpochTime`, whose SQL comes from
     `Dialect.epochTime` (the generator hands the dialect a marker for the operand, because the operand is a fragment
     with bound values). On a captured `Instant` the count is taken in Java (`ColumnResolver.epochTime`).
     `Dialect.DEFAULT` refuses it.
   - `Collection.contains` and `Map.containsKey/containsValue` become `IN`.
   - `Optional.isPresent/isEmpty` become `IS [NOT] NULL`, and `Optional.get()` unwraps.
   - Number `xxxValue()`/`valueOf`, `List.of`, and `Selects.*`.
   - `x.compareTo(y) <op> 0` is unwrapped to `x <op> y` (`ClauseBuilder.unwrapCompareTo`). This is how to compare
     `BigDecimal`.
   - `+ - * /` and unary minus work. String `+` becomes `CONCAT(...)`. `== null` / `!= null` work. Block-bodied
     lambdas with local variables work.
   - Integer `%` (`IREM`/`LREM`) becomes `Remainder` -> `SqlRemainder`, written `MOD(a, b)` on every database.
   - `Divide` and `SqlDivide` carry the Java type from the opcode (`IDIV` -> `Integer`, `LDIV` -> `Long`, ...).
     `SqlDivide.isIntegral()` makes the generator write `Dialect.integerDivision()` (`DIV` on MariaDB) instead of `/`.
   - Refused with a `DecoderException`: `instanceof`, `%` on `float`/`double`, bitwise operators and shifts, `switch`,
     varargs, and a ternary that yields a non-boolean.
5. **SQL model** (`sql/parser/`):
   - `QueryParser.parseChain(Link, TableMapper)` walks the chain and builds `sql/structure/SqlQuery`.
   - `ColumnResolver` turns a `Value` into a `SqlColumn`. `ClauseBuilder` turns a `Value` into a `SqlClause`/`SqlPart`.
   - A lambda parameter maps to a table **by position** among the scope's FROM/JOIN tables, not by its declared type
     (`ColumnResolver.tableFor`). `Context` holds the mapper, captured args and table types, and nests for sub-queries.
   - **Anything that is not a column is evaluated in Java at parse time and bound as a parameter.** That covers
     captured variables, fields of captured objects, method calls on captured objects (via reflection,
     `setAccessible`), and static calls such as `LocalDate.now()` (`Values.callMethod`/`callStaticMethod`).
6. **SQL text** (`sql/generator/SqlGenerator`):
   - Produces a `SqlFragment` with SQL containing `?` placeholders, plus the bound params. All values are bound;
     only identifiers and the `LIMIT`/`OFFSET` ints are literal text.
   - Arithmetic is bracketed by precedence (`SqlGenerator.operation`): a left operand that binds more loosely than
     its operator, and a right operand that binds as loosely or more loosely. Before 2.1 there were none, and
     `(a - b) / c` came out as `a - b / c`.
   - A select-list expression that is also in `GROUP BY` and contains a bound value is written `expr AS tl_N`, and
     `GROUP BY`/`ORDER BY` name `tl_N` (`SqlGenerator.aliases`). PostgreSQL does not accept `(x - $1) / $2` in the
     select list as the same expression as `(x - $3) / $4` in the `GROUP BY`. H2 refuses positional `GROUP BY 1`,
     which is why an alias is used.
   - Whole-row selects list every column explicitly in mapper order. Rows are read **by position**.
   - Identifiers go through `IdentifierQuoter`. `IdentifierMode.AUTO` (the default) quotes only non-plain names and
     a conservative reserved-word list. The quote string comes from `DatabaseMetaData`.
7. **Execution and unpacking**:
   - `SqlDatabase.query` runs a `PreparedStatement` and binds values. `java.util.Date` and `Instant` are bound as
     `Timestamp`. Every statement and its parameters are logged through `System.Logger`
     (`me.legrange.typelink.SqlDatabase`) at `DEBUG` before it runs.
   - `sql/unpack/Readers` reads columns per type, and `Unpack` collates them into objects or `RowN` via
     `TableMapper.assemble`.
   - `RowN` are sealed; their only implementations are the package-private records in `RowValues`, made with
     `Row2.of(...)` and friends (`Rows.makeRow` dispatches on size). Rows compare by value, position by position.
     Until issue #5 they were `java.lang.reflect.Proxy` instances (which cannot implement a sealed interface) whose
     `equals` compared a row with itself: every test that compared rows checked only their count. `Row.get(SelectFunction)`
     never worked and is deprecated for removal.
   - A whole-row select lists its tables in `Link.tables()` order. That walks the chain back to the `FROM` and
     reverses the result, so a multi-table `FromLink`'s types are added reversed; until issue #6 they were not, and
     `from(A, B).list()` selected `B, A`. Lambda parameters never used `tables()`: `Context.types()` comes from
     `QueryParser.types(list)`, which is why the `WHERE` was right all along.

## Conventions and how to change things

- **Writes have their own SQL models**, not a `SqlQuery` with parts ignored: `SqlDelete`, `SqlUpdate`, `SqlInsert`
  (with `SqlAssignment`), built by `QueryParser.parseDelete` / `parseUpdate` / `parseInsert` from the table and `WHERE`
  only, written by `SqlGenerator.generateDelete` / `generateUpdate` / `generateInsert` and run by
  `SqlDatabase.executeDelete` / `executeUpdate` / `executeInsert` through its private `write(...)`, which supplies the
  transaction. The `Link` chain for writes is `Update1`/`SetLink1`, `Link1.delete()` and friends. `Json` does not
  handle them. The `UPDATE` writes the assigned column unqualified on the left (PostgreSQL refuses a qualified one)
  and everything else qualified.
- **Dialects**: `sql/generator/Dialect` holds the places where SQL differs: `limit(limit, offset)`,
  `supportsFullOuterJoin()`, `integerDivision()` and `epochTime(operand, unit)`. Its defaults are what was emitted
  before dialects existed (`LIMIT n OFFSET m`, `FULL OUTER JOIN`, `/`; `epochTime` throws). `Dialect.H2`,
  `Dialect.MARIADB` (also MySQL) and `Dialect.POSTGRESQL` are provided, and `Dialect.detect(DatabaseMetaData)` picks
  one by product name. `SqlDatabase` resolves a `null` dialect (the builder's default since 2.1) lazily with
  `detect`, the way it resolves the identifier quoter. It is passed through `SqlGenerator.generate`, a `SqlDatabase`
  constructor and `WithMapper.dialect(...)`. Every new method needs a real implementation in all three dialects and
  tests on all three databases. Add a method only when a real database needs it (`CONCAT` and `MOD` are
  deliberately not ones: they are the same everywhere).

- Sealed interfaces with exhaustive `switch` and pattern matching are used throughout. **When you add a subtype to
  `Value`, `Expression`, `SqlColumn`, `SqlClause` or similar, the compiler shows you every switch to update.**
- `type-link.json/Json.java` dispatches on `getSimpleName()` strings (`"SqlEq" -> ...`), so **it is not
  compiler-checked**. Add any new `Sql*` type there by hand.
- To support a new Java method in lambdas:
  1. Add the lookup in `Virtual`/`Static`.
  2. Add a `lambda/structure` node if needed.
  3. Handle it in `ClauseBuilder` and/or `ColumnResolver`.
  4. Add an `Sql*` node, emit it in `SqlGenerator`, and add it to `Json`.
  5. Add a `CapturingDatabase` test, and a `DatabaseTest` if the semantics depend on the database.
- Error messages for internal invariants end in `"BUG!"`, but many user-reachable messages do too. Don't read
  "BUG!" as proof of an internal defect.
- Code comments are long and explain *why* (often a past bug). Keep that style. Javadoc is written as prose
  paragraphs.
- Tests, under `test/src/test/java`:
  - Classes are named `Test_NNNN_Description`; the number groups the topic (0xxx basics, 4xxx sub-queries,
    5xxx-6xxx decoding, 7xxx concurrency/reloading/optional, 71xx writes, 9000 SQL injection).
  - `database/rec/*` and `database/bean/*` extend `DatabaseTest`/`BeanDatabaseTest`. They are `@TestTemplate`s,
    run per database, and compare results against hand-written SQL. Schema: `test/src/test/resources/schema.sql`;
    fixtures in `rec/`, `bean/` and `TestData`.
  - `decoding/*` uses `CapturingDatabase`, which runs no SQL. They assert on `db.sql()`/`db.params()`, so they are
    fast and need no database.
  - `optional/*` uses a custom `OptionalMapper` for `Optional`-returning getters.
  - `Test_7200_Arithmetic`, `Test_7210_EpochTime`, `Test_7220_TimeBuckets` (grouping a time series into buckets, the
    query that motivated 2.1) and `Test_7230_FourColumnJoins` build their own tables per test the same way; their
    generated-SQL side is `Test_5110_ArithmeticGrouping`, `Test_5120_IntegerDivisionAndModulo`, `Test_5130_EpochTime`.
    Expected values are computed in Java over the rows read back. `Test_7240_InstantZone` seeds rows as SQL literals
    (UTC wall-clock time, outside type-link) and checks filters, epoch counts and read-back against them, also with a
    `+05:30` instant zone; it fails on a UTC JVM if binding goes back to `Timestamp.from`.
  - The write tests (`Test_7100_Transactions`, `Test_7110_Delete`, `Test_7120_Update`, `Test_7130_Insert`) are
    `@TestTemplate`s too. They build their own tables per test (`@BeforeEach`), using `database/testing/WriteSupport`
    (DDL runner, the auto-increment key definition that differs per database, a database whose connections have
    auto-commit off). The decoding side is `Test_5060_Dialect` and `Test_5070`-`5090` (delete, update, insert), which
    use `CapturingDatabase.deleteSql()`/`updateSql()`/`insertSql()`.
  - H2's identity counter does not advance on explicit ids, MariaDB's does; tests that mix explicit and generated keys
    use explicit ids from 1001 up and do not assert on the generated values.

## Sharp edges / behaviour worth knowing

- **Outside `transaction()` each query borrows and closes a connection** (`SqlDatabase.readFromSql` uses
  try-with-resources). Inside one, the `tx` database hands the library a proxy of the transaction's connection whose
  `close()` does nothing, which is also how to run inside a caller's own transaction: the supplier must hand out such
  a non-closing proxy. A query built from the outer `db` inside the callback borrows its own connection and is
  **outside** the transaction.
- **Writes are single-table and portable-subset only.** No upsert, no `RETURNING`, no multi-table `UPDATE`/`DELETE`, no
  `INSERT ... DEFAULT VALUES` (a table whose every column is generated is refused). `insertWithKey` relies on
  JDBC generated keys, read by position when the result has one column (H2, MariaDB) and by name when it has several
  (PostgreSQL returns every column).
- **Three dialects (H2, MariaDB/MySQL, PostgreSQL).**
  - All of them use `LIMIT n OFFSET m` and `CONCAT(...)`, so SQL Server and Oracle (pre-12c syntax) are not
    supported until a dialect for them exists.
  - The `fullJoin` test only runs its assertion on PostgreSQL; MariaDB has no FULL JOIN (`Dialect.MARIADB` refuses it).
- **Instants are stored as wall-clock time in the instant zone** (`WithMapper.instantZone(ZoneOffset)`, UTC by
  default; a `SqlDatabase` field). `SqlDatabase.bindable` binds an `Instant` or plain `java.util.Date` as
  `LocalDateTime.ofInstant(x, zone)`, and a `java.sql.Timestamp` as its `toLocalDateTime()` (H2 otherwise shifts it by
  the JVM/session zone difference). `ResultSetFunctions.instantReader` reads `getObject(i, LocalDateTime.class)` back
  in the zone, so the readers take a `ZoneOffset` (`Readers.getReaders(mapper, column, zone)`; the zone-less overloads,
  which the test harness uses for its control SQL, mean UTC). `Dialect.epochTime` is zone-free - the count as if the
  wall-clock time were UTC (`EXTRACT(EPOCH FROM t)` on H2/PostgreSQL, `TIMESTAMPDIFF(MICROSECOND, '1970-01-01
  00:00:00', t)` divided by 1000 and floored twice on MariaDB, because MariaDB rounds a division to 4 decimals
  before `FLOOR`, so `/ 1000000` turned `.999999` into the next second) - and `SqlGenerator.epochTime` subtracts the zone's offset as a literal. Up to 2.1
  the JVM's zone was used for binding/reading and the session's for epoch counts (`UNIX_TIMESTAMP`, casts to
  `TIMESTAMPTZ`), which needed `forceConnectionTimeZoneToSession=true` on MariaDB and broke against UTC-stored data
  (FiveNines/HeliORM) on a non-UTC JVM. Columns *with* a zone (MariaDB `TIMESTAMP`, `TIMESTAMPTZ`) still convert
  through the session's zone; `schema.sql` uses `timestamp`, which on MariaDB is such a column, and stays consistent
  only because every session in a run has the same zone.
- **A captured variable is a bound constant everywhere a value lambda is read**, including as an operand of arithmetic
  (`c.id() * bump`) in a projection, a `where`, an `orderBy` and a `setExpr`. `ColumnResolver.column` takes an `Argument`
  for a table only when `isRowParameter()`, and `columns(Context, Lambda)` binds the lambda's captured values the way
  `ClauseBuilder` does (a nested lambda with none of its own keeps the enclosing scope's). Before this, only a
  comparison against a captured variable worked.
  - A captured `null` in arithmetic is a `NULL` parameter, so the result is `NULL` (Java would throw an NPE; the query
    follows SQL, as for a comparison). Reading a projection back needs the result's type: `Types.promote` lets the other
    operand decide when one is a null constant. Like every computed number, a `NULL` result reads as zero.
- `.where(a).or(b).and(c)` folds left: `(a OR b) AND c`. The generator adds parentheses where precedence requires.
  Within a single lambda, Java's `&&`/`||` precedence applies.
- An empty `IN` list becomes `1 = 0` (and `NOT IN` becomes `1 = 1`). Enums bind as `name()`. `char` literals compared
  to `char` columns are turned back into strings. `BigInteger` binds as `BigDecimal`.
- A bare boolean column used as a predicate (`i -> i.paid()`) becomes `col = true`.
- Calling methods on captured objects runs them with reflection **while the query is built**. They must be
  side-effect free.
- On a decode failure, `LambdaParser.body` logs the bytecode (`BytecodePrinter.toText`) at `DEBUG` on the
  `me.legrange.typelink.lambda.parser.LambdaParser` logger before rethrowing. Nothing in core writes to standard output.
- `validate-queries` checks only failures that hold regardless of context: it calls `BytecodeParser` directly and
  `UnrepresentableValues` for value lambdas, without a mapper or `Context`. Mapping errors (a getter that isn't a
  column) still surface only at run time.
- `StoredTypes` caches column types per mapper instance in a `WeakHashMap`. It assumes a mapper describes a type the
  same way for its whole lifetime.
- Decoding is thread-safe (`Test_7000_ConcurrentDecoding`) and handles reloaded classes (`Test_7010_ReloadedClasses`).

## Known stale bits (cleanup candidates)

- The class Javadoc of `Test_6040_LocalVariablesInLambdaBody` and `Test_6050_InstanceOfIsSilentlyWrong` says "this
  test currently fails". Both pass now. (`Test_6060`'s was rewritten in 2.1.)
- The `CapturingDatabase` Javadoc example still shows `SELECT Invoice.*`; the generator now lists columns.
