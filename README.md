# type-link

Type-safe SQL queries for Java, written as ordinary lambdas.

```java
var overdue = db.from(Invoice.class)
        .join(Client.class, (i, c) -> i.clientId().equals(c.id()))
        .where((i, c) -> i.dueDate().isBefore(today) && c.name().equals("Acme Corp"))
        .orderBy(Invoice::dueDate)
        .list();
```

That is not a string, and it is not a DSL that imitates SQL with method names. It is a Java
lambda, checked by the compiler. type-link reads the lambda's bytecode and generates the SQL:

```sql
SELECT Invoice.id, Invoice.clientId, Invoice.dueDate, ..., Client.id, Client.name, ...
  FROM Invoice INNER JOIN Client ON Invoice.clientId = Client.id
 WHERE Invoice.dueDate < ? AND Client.name = ? ORDER BY Invoice.dueDate
```

Rename a column and the query fails to compile. Get the types wrong and the query fails to
compile. There is no mapping file to keep in step, and no string to get wrong at run time.

## Installing

```xml
<dependency>
    <groupId>me.legrange.typelink</groupId>
    <artifactId>type-link.core</artifactId>
    <version>2.2.0</version>
</dependency>
```

Requires **Java 25**.

## Setting up

A `Database` needs two things: where connections come from, and how your classes map to tables.

```java
Database<Record> db = DatabaseBuilder.of(Record.class)
        .connection(() -> {
            try {
                return dataSource.getConnection();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        })
        .mapper(TableMapper.RECORD_MAPPER)
        .build();
```

`connection()` takes a `java.util.function.Supplier<Connection>`, which cannot throw a checked
exception, so `dataSource::getConnection` on its own does not compile. Each query takes a
connection from the supplier and closes it when done, so hand it a pool.

Mappers:

| mapper | for |
|---|---|
| `TableMapper.RECORD_MAPPER` | Java records — the simple class name is the table, the component names are the columns |
| `new BeanMapper<>(Base.class)` | JavaBeans — `getFoo()` is the `foo` column; needs a no-arg constructor and setters |
| `TableMapper` | the interface, where neither fits |

Implementing `TableMapper` yourself is the intended path for anything with its own idea of how
classes become tables. It is how [ObjDB](https://github.com/GideonLeGrange) drives type-link
against an existing schema whose column naming it already owns.

## What you can write

Queries over one to four tables, joined with a lambda over both sides:

```java
db.from(Invoice.class)
  .join(Client.class, (i, c) -> i.clientId().equals(c.id()))
  .join(Person.class, (_, c, p) -> c.id().equals(p.clientId()))
  .where((_, _, p) -> p.name().equals("Bob Jones"))
  .list();
```

A fourth table works the same way, either by chaining `join()` or by naming all four in `from()`:

```java
db.from(Invoice.class, Client.class, Person.class, Meeting.class)
  .where((i, c, p, m) -> i.clientId().equals(c.id()) && c.id().equals(p.clientId()) && c.id().equals(m.id()))
  .list();
```

Aggregates, grouping and ordering:

```java
db.from(Invoice.class).where(i -> i.paid()).sum(Invoice::amount);
db.from(Invoice.class).avg(Invoice::amount);
db.from(Invoice.class).groupBy(Invoice::clientId).list(Invoice::clientId, Invoice::amount);
```

Projections, so a query returns the columns you asked for rather than whole rows:

```java
List<String> names = db.from(Client.class).list(Client::name);
List<Row2<String, Long>> pairs = db.from(Client.class).list(Client::name, Client::id);
```

Sub-queries, by putting one query inside another's lambda:

```java
db.from(Invoice.class)
  .where(i -> i.amount() > db.from(Invoice.class).avg(Invoice::amount))
  .list();
```

Also `having()`, `distinct()`, `limit()`, `orderByDescending()`, left/right/full outer joins,
`count()`, `min()`, `max()`, and arithmetic inside an aggregate.

### Arithmetic and time

`+`, `-`, `*`, `/` and integer `%` work anywhere a value can appear: in `where`, in a projection,
in `groupBy`, `having`, `orderBy`, inside an aggregate and in `setExpr`. The SQL evaluates them
as Java does. Brackets are kept where SQL would otherwise group differently. `int` and `long`
division truncates toward zero on every database (see [Databases and dialects](#databases-and-dialects)).
Integer `%` is written `MOD(a, b)`. `%` on a `float` or `double` is refused.

`Instant.getEpochSecond()` and `Instant.toEpochMilli()` on a column become a `BIGINT` expression,
so a time can take part in arithmetic. Combined with a four-column projection, this down-samples
a time series in the database: each bucket of time gives one point with its minimum, average
and maximum.

```java
long from = rangeStart.getEpochSecond();
long bucket = Duration.between(rangeStart, rangeEnd).getSeconds() / 300;   // 300 points

List<Row4<Long, Long, Double, Long>> points = db.from(Measurement.class)
        .where(m -> m.series().equals(series) && m.time().isAfter(rangeStart) && m.time().isBefore(rangeEnd))
        .groupBy(m -> (m.time().getEpochSecond() - from) / bucket)
        .orderBy(m -> (m.time().getEpochSecond() - from) / bucket)
        .list(m -> (m.time().getEpochSecond() - from) / bucket,
              m -> min(m.minimum()),
              m -> avg(m.average()),
              m -> max(m.maximum()));
```

`list(...)` and `aggregate(...)` take up to four functions for any number of tables.

The aggregate helpers in `Selects` come in two forms that mean the same thing:
`m -> min(m.minimum())`, and `min(m -> m.minimum())` (or `min(Measurement::minimum)`).

## Databases and dialects

type-link is tested on H2, MariaDB and PostgreSQL. Most of the SQL it writes is the same for all
of them. Where it differs, it comes from a `Dialect`:

| | `Dialect.H2` | `Dialect.MARIADB` (also MySQL) | `Dialect.POSTGRESQL` | `Dialect.DEFAULT` |
|---|---|---|---|---|
| `int`/`long` division | `a / b` | `a DIV b` | `a / b` | `a / b` |
| `getEpochSecond()` | `EXTRACT(EPOCH FROM t)` | `TIMESTAMPDIFF(MICROSECOND, '1970-01-01 00:00:00', t)`, divided down | `EXTRACT(EPOCH FROM t)` | refused |
| `FULL OUTER JOIN` | yes | refused | yes | yes |

(The epoch expressions are rounded down, as Java rounds them, and corrected by the instant zone's offset; see
below.)

A database built without `.dialect(...)` asks the JDBC driver which product it is, the first time
it needs to know, and uses the matching dialect. For any other product it uses `Dialect.DEFAULT`,
which is what type-link wrote before dialects existed. To choose one yourself:

```java
DatabaseBuilder.of(Record.class).connection(...).mapper(...).dialect(Dialect.MARIADB).build();
```

To support another database, implement `Dialect` and override only what differs.

**Time zones.** type-link stores an `Instant` (and a `java.util.Date`) in a column without a time
zone - MariaDB and MySQL `DATETIME`, H2 and PostgreSQL `TIMESTAMP [WITHOUT TIME ZONE]` - as its
wall-clock time in **UTC**. It binds values that way, reads them back that way, and counts
`getEpochSecond()` and `toEpochMilli()` that way, so the JVM's time zone and the database
session's play no part. Data written on a machine in one zone reads the same on a machine in
another, and agrees with anything else that stores instants as UTC.

To keep instants in another fixed zone, name its offset:

```java
DatabaseBuilder.of(Record.class).connection(...).mapper(...).instantZone(ZoneOffset.ofHours(2)).build();
```

It is an offset, not a region such as `Europe/Paris`: with summer time, an hour each autumn would
stand for two instants, and counting epoch seconds in SQL would need the database's time-zone
tables.

A column *with* a time zone (MariaDB `TIMESTAMP`, PostgreSQL `TIMESTAMPTZ`) converts values
through the session's zone on the way in and out. type-link does not set the session's zone, so
keep instants in zone-less columns, or keep the session in the instant zone. A `java.sql.Timestamp`
you pass yourself keeps JDBC's meaning, its wall-clock time in the JVM's zone.

**Grouping by a computed value.** Every value is bound as a parameter. PostgreSQL does not treat
`(x - $1) / $2` in the select list and `(x - $3) / $4` in the `GROUP BY` as the same expression.
So when a grouped expression is also selected and contains a bound value, type-link names it in
the select list (`AS tl_1`), then groups and orders by that name. Avoid columns named `tl_1`,
`tl_2`, and so on.

**Seeing the SQL.** Each statement and its bound values are logged through `System.Logger` at
`DEBUG`, under the logger name `me.legrange.typelink.SqlDatabase`. With plain java.util.logging,
set that logger to `FINE`. With SLF4J or Log4j bridging `System.Logger`, set it to `DEBUG`.

## Changes in 2.2

- **Instants are stored as UTC wall-clock time.** An `Instant` or `java.util.Date` is bound, read
  back and counted (`getEpochSecond()`, `toEpochMilli()`) as its wall-clock time in UTC, or in the
  zone given to the new `instantZone(ZoneOffset)`. In 2.1 binding and reading used the JVM's
  default zone and epoch counts the session's, so the three agreed only when both zones matched,
  and stored data meant different instants on machines in different zones. Data that 2.1 wrote
  from a JVM not on UTC is shifted by that zone's offset; build with
  `instantZone(...)` set to that zone's offset to keep reading it (exactly so only if the zone has
  no summer time).
- **MariaDB's epoch counts work before 1970**, where `UNIX_TIMESTAMP` gave `NULL`.
- The MariaDB driver setting `forceConnectionTimeZoneToSession=true`, which 2.1 needed, is no
  longer needed.

## Changes in 2.1

These change the behaviour of existing code:

- **The dialect is detected.** A database built without `.dialect(...)` now uses `Dialect.H2`,
  `Dialect.MARIADB` or `Dialect.POSTGRESQL` to match the database, where 2.0 always used
  `Dialect.DEFAULT`. On MariaDB and MySQL, `int` and `long` division therefore truncates as in
  Java, where 2.0 gave a decimal (`7 / 2` was `3.5`). `fullJoin` on MariaDB is refused by type-link
  with a `SqlGenerateException`, where 2.0 sent it to the database, which refused it.
  Pass `.dialect(Dialect.DEFAULT)` to get 2.0's SQL.
- **Arithmetic keeps its brackets.** `(a - b) / c` was written `a - b / c` and computed something
  else. Any query whose arithmetic needed brackets now gives a different, correct answer.
- **Integer `%` is translated** to `MOD(a, b)` rather than refused.
- **`Selects.sum`, `min` and `max` of a value** are overloaded per boxed number type
  (`Long min(Long)`, `Integer min(Integer)`, `BigDecimal min(BigDecimal)`, …) instead of one
  generic `<N extends Number> N min(N)`, so that `min(m -> m.minimum())` compiles. Code compiled
  against 2.0 still runs. Generic code that passes an `N extends Number` now gets `Number` back.
- **Rows compare by value.** Two `Row2`s (and so on) are equal when their values are equal
  position by position, and equal rows have equal hash codes. In 2.0 any row equalled any object
  and `hashCode` threw. `Row1` to `Row4` are now sealed, so code outside type-link can no longer
  implement them; create rows with `Row2.of(a, b)` and its siblings. `Row.get(SelectFunction)`
  never worked and is deprecated for removal.
- **A multi-table `from` returns its tables in order.** `from(Invoice.class, Client.class).list()`
  gave rows whose `v1()` was the `Client` in 2.0; it is now the `Invoice`. A `join` chain was
  always right.

## Changing data

Deletes, updates and inserts are written the same way, over a single table. They stay in the
portable subset of SQL: no upsert, no `RETURNING`, no multi-table `UPDATE` or `DELETE`.

```java
db.from(Invoice.class).where(i -> i.paid()).delete();          // returns the row count

db.from(Invoice.class)
  .where(i -> i.clientId().equals(clientId))
  .set(Invoice::status, "PAID")
  .setExpr(Invoice::total, i -> i.total() * 2)
  .update();                                                   // returns the row count

db.insert(invoice);
db.insertAll(invoices);                                        // one JDBC batch
long id = db.insertWithKey(new Invoice(null, clientId, dueDate), Invoice::id);
```

A forgotten `where` does not compile. To change every row you must say so with `deleteAll()`,
`setAll(...)` or `setAllExpr(...)`. `insertWithKey` leaves the named column out, reads the
value the database made back through JDBC generated keys, and returns that value, so you build
the saved row from it if you want one. Nothing else the database may have changed on the way in
(a default, a trigger) is read back. Inserting needs a mapper that implements `TableMapper.disassemble`; `RECORD_MAPPER` and
`BeanMapper` do.

Outside a transaction every write runs in a transaction of its own. To group several:

```java
db.transaction(tx -> {
    tx.from(Invoice.class).where(i -> i.id() == 7).set(Invoice::status, "PAID").update();
    tx.insert(receipt);
    return null;
});
```

The work runs on one connection. It commits when the lambda returns and rolls back, rethrowing
the same exception, when it throws. Use the `tx` you are handed: queries built from `db` borrow
their own connections and are outside the transaction. A nested `tx.transaction(...)` joins the
running one, and if it fails and you swallow the exception, the outer call rolls back and throws
rather than committing. `db.transaction(Isolation.REPEATABLE_READ, tx -> ...)` picks an
isolation level.

Tested against **H2**, **MariaDB** and **PostgreSQL**.

## Catching mistakes at build time

Not everything a lambda can express can become SQL. A predicate that calls a helper method, for
instance, cannot — the decoder reads one method body and does not follow calls out of it. Left
alone, that surfaces when the query runs.

The Maven plugin finds them at build time instead:

```xml
<plugin>
    <groupId>me.legrange.typelink</groupId>
    <artifactId>type-link.plugins</artifactId>
    <version>2.2.0</version>
    <executions>
        <execution><goals><goal>validate-queries</goal></goals></execution>
    </executions>
</plugin>
```

## One thing to know about your build

**Do not strip debug information** from classes containing queries, or rather — if you do, test
that you have.

type-link reads argument types from the method descriptor, which is always present, so a
stripped build works. It has not always: an earlier decoder read them from the
`LocalVariableTable` attribute, which exists only in a debug build, and a release build
configured to strip it turned every query into a `NullPointerException` deep in the parser, with
nothing in the failure pointing at a build setting.

There is a `no-debug-info` Maven profile that runs the whole suite against stripped classes, and
a test that strips the attribute in-process during a normal build. If you are building this from
source, `mvn -P no-debug-info clean verify` is worth running from clean.

## Modules

| module | what it is |
|---|---|
| `type-link.core` | the library |
| `type-link.json` | reading and writing queries as JSON |
| `type-link.plugins` | the Maven plugin above |
| `test` | the test suite — not published |

## Licence

Apache License 2.0 — see [LICENSE](LICENSE).
