package database.testing;

import me.legrange.typelink.SqlDatabase;
import me.legrange.typelink.TableMapper;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * What the tests of writes need beyond {@link DatabaseTest}: running DDL, the one piece of DDL that differs between
 * databases (the auto-increment key), and a database whose connections arrive with auto-commit off, like those of a
 * pool that is configured that way.
 */
public final class WriteSupport {

    private WriteSupport() {
    }

    /** Runs each statement on its own connection from {@code db}. */
    public static void execute(TestDatabase db, String... statements) {
        try (var con = db.getConnection(); var st = con.createStatement()) {
            for (var statement : statements) {
                st.execute(statement);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /** The definition of an integer primary key column named {@code id} that the database fills in itself. */
    public static String autoKey(TestDatabase db) {
        return switch (product(db)) {
            case "PostgreSQL" -> "id SERIAL PRIMARY KEY";
            default -> "id INT AUTO_INCREMENT PRIMARY KEY";
        };
    }

    /** What the JDBC driver calls the database: {@code H2}, {@code MariaDB} or {@code PostgreSQL}. */
    public static String product(TestDatabase db) {
        try (var con = db.getConnection()) {
            return con.getMetaData().getDatabaseProductName();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /** A database over {@code db} whose connections have auto-commit switched off when the library gets them. */
    public static SqlDatabase<Record> withoutAutoCommit(TestDatabase db) {
        return new SqlDatabase<>(() -> {
            try {
                Connection con = db.getConnection();
                con.setAutoCommit(false);
                return con;
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }, TableMapper.RECORD_MAPPER);
    }

    /** A database over {@code db} that exposes {@link SqlDatabase}, for what the builder's {@code Database} hides. */
    public static SqlDatabase<Record> sql(TestDatabase db) {
        return new SqlDatabase<>(() -> {
            try {
                return db.getConnection();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }, TableMapper.RECORD_MAPPER);
    }

    /** As {@link #sql(TestDatabase)}, storing instants as wall-clock time in {@code instantZone}. */
    public static SqlDatabase<Record> sql(TestDatabase db, java.time.ZoneOffset instantZone) {
        return new SqlDatabase<>(() -> {
            try {
                return db.getConnection();
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        }, TableMapper.RECORD_MAPPER, me.legrange.typelink.IdentifierMode.AUTO, null, instantZone);
    }
}
