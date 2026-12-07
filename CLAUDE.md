# type-link — context for AI assistants

Read this instead of re-reading the repo. Paths are relative to the repo root. Symbols are named rather than line
numbers, so grep for them.

## What it is

Type-safe SQL for Java: query predicates and projections are ordinary **serializable lambdas**. At run time the
library reads each lambda's **bytecode** (JDK `java.lang.classfile` API) and turns it into SQL.

```java
db.from(Invoice.class)
  .join(Client.class, (i, c) -> i.clientId().equals(c.id()))
  .where((i, c) -> i.dueDate().isBefore(today) && c.name().equals("Acme Corp"))
  .orderBy(Invoice::dueDate)
  .list();
```

- **Java 25** (`maven.compiler.source/target` 25, not `release`). It uses preview-free JDK 25 features: the ClassFile
  API, `_` unnamed variables, record patterns, and sealed hierarchies everywhere.
- Maven multi-module, groupId `me.legrange.typelink`, version in root `pom.xml` (currently 1.5.2). Apache 2.0.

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
- As of 2026-12, the suite has 810 tests and all pass on H2.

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
  - `list(f1[, f2[, f3]])` returns projections, as `V1` or `Row2`/`Row3`.
  - Aggregates: `sum/min/max/avg/count()/count(f)/aggregate(...)`. They run SQL and return the first row.
- **Clauses**: `where`, `and`, `or`, `join/leftJoin/rightJoin/fullJoin`, `groupBy` (up to 3 at once),
  `having`, `orderBy/orderByDescending/thenBy/thenByDescending`, `limit(n[, offset])`, `distinct()`.
- Inside `having`/`list` lambdas, use the static helpers in `Selects` (`sum(x)`, `count(row)`, `avg(x)`…). They are
  markers the decoder recognises, not real computations.
- **Sub-queries**: write `db.from(...)...` inside a lambda. The decoder sees calls on a `Database`/`Clause` and
  rebuilds the chain (`SubQueryParser.buildChain`, which matches by method name). Correlated references to the outer
  row work.
- `QueryParser.parsePredicate(QueryPredicate1, Class, TableMapper)` compiles a single predicate to a `SqlClause`.
  External callers (ObjDB) use it for row-level rules.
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
   - `Collection.contains` and `Map.containsKey/containsValue` become `IN`.
   - `Optional.isPresent/isEmpty` become `IS [NOT] NULL`, and `Optional.get()` unwraps.
   - Number `xxxValue()`/`valueOf`, `List.of`, and `Selects.*`.
   - `x.compareTo(y) <op> 0` is unwrapped to `x <op> y` (`ClauseBuilder.unwrapCompareTo`). This is how to compare
     `BigDecimal`.
   - `+ - * /` and unary minus work. String `+` becomes `CONCAT(...)`. `== null` / `!= null` work. Block-bodied
     lambdas with local variables work.
   - Refused with a `DecoderException`: `instanceof`, `%`, bitwise operators and shifts, `switch`, varargs, and a
     ternary that yields a non-boolean.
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
   - Whole-row selects list every column explicitly in mapper order. Rows are read **by position**.
   - Identifiers go through `IdentifierQuoter`. `IdentifierMode.AUTO` (the default) quotes only non-plain names and
     a conservative reserved-word list. The quote string comes from `DatabaseMetaData`.
7. **Execution and unpacking**:
   - `SqlDatabase.query` runs a `PreparedStatement` and binds values. `java.util.Date` and `Instant` are bound as
     `Timestamp`.
   - `sql/unpack/Readers` reads columns per type, and `Unpack` collates them into objects or `RowN` via
     `TableMapper.assemble`.

## Conventions and how to change things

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
    5xxx-6xxx decoding, 7xxx concurrency/reloading/optional, 9000 SQL injection).
  - `database/rec/*` and `database/bean/*` extend `DatabaseTest`/`BeanDatabaseTest`. They are `@TestTemplate`s,
    run per database, and compare results against hand-written SQL. Schema: `test/src/test/resources/schema.sql`;
    fixtures in `rec/`, `bean/` and `TestData`.
  - `decoding/*` uses `CapturingDatabase`, which runs no SQL. They assert on `db.sql()`/`db.params()`, so they are
    fast and need no database.
  - `optional/*` uses a custom `OptionalMapper` for `Optional`-returning getters.

## Sharp edges / behaviour worth knowing

- **Each query borrows and closes a connection** (`SqlDatabase.readFromSql` uses try-with-resources). There is no
  transaction API. To run inside a caller's transaction, the supplier must hand out a non-closing proxy.
- **Read-only.** There is no INSERT, UPDATE or DELETE. The library only does SELECT.
- **One SQL dialect.**
  - It uses `LIMIT n OFFSET m`, `CONCAT(...)` and `FULL OUTER JOIN`, so SQL Server and Oracle (pre-12c syntax) are
    not supported.
  - The `fullJoin` test only runs its assertion on PostgreSQL; MariaDB has no FULL JOIN.
- `.where(a).or(b).and(c)` folds left: `(a OR b) AND c`. The generator adds parentheses where precedence requires.
  Within a single lambda, Java's `&&`/`||` precedence applies.
- An empty `IN` list becomes `1 = 0` (and `NOT IN` becomes `1 = 1`). Enums bind as `name()`. `char` literals compared
  to `char` columns are turned back into strings. `BigInteger` binds as `BigDecimal`.
- A bare boolean column used as a predicate (`i -> i.paid()`) becomes `col = true`.
- Calling methods on captured objects runs them with reflection **while the query is built**. They must be
  side-effect free.
- On a decode failure, `LambdaParser.body` **prints the bytecode to `System.out`** before rethrowing.
- `validate-queries` checks only failures that hold regardless of context: it calls `BytecodeParser` directly and
  `UnrepresentableValues` for value lambdas, without a mapper or `Context`. Mapping errors (a getter that isn't a
  column) still surface only at run time.
- `StoredTypes` caches column types per mapper instance in a `WeakHashMap`. It assumes a mapper describes a type the
  same way for its whole lifetime.
- Decoding is thread-safe (`Test_7000_ConcurrentDecoding`) and handles reloaded classes (`Test_7010_ReloadedClasses`).

## Known stale bits (cleanup candidates)

- The class Javadoc of `Test_6040_LocalVariablesInLambdaBody`, `Test_6050_InstanceOfIsSilentlyWrong` and
  `Test_6060_CrypticUnsupportedConstructMessages` says "this test currently fails". All three pass now.
- The `CapturingDatabase` Javadoc example still shows `SELECT Invoice.*`; the generator now lists columns.
