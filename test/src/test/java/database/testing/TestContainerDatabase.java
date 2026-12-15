package database.testing;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.shaded.org.bouncycastle.util.io.Streams;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.SQLException;

import static database.testing.TestData.populateData;

public final class TestContainerDatabase implements TestDatabase {

    public static TestContainerDatabase MARIADB = new TestContainerDatabase(DatabaseContainers.MARIADB);
    public static TestContainerDatabase POSTGRES = new TestContainerDatabase(DatabaseContainers.POSTGRES);

    private final JdbcDatabaseContainer<?> container;
    private HikariDataSource dataSource;

    public TestContainerDatabase(JdbcDatabaseContainer<?> container) {
        this.container = container;
    }

    private HikariDataSource getDataSource() {
        var config = new HikariConfig();
        // No time-zone settings: type-link binds and reads instants as zone-less wall-clock time in its instant zone
        // and counts epoch seconds without the session's zone, so the session may be in any zone. Up to 2.1 this URL
        // carried forceConnectionTimeZoneToSession=true, to make the MariaDB session's zone the JVM's.
        config.setJdbcUrl(container.getJdbcUrl() + (container.getJdbcUrl().contains("?") ? "&" : "?") + "useSSL=false");
        // The session is put in a zone that is neither UTC (the instant zone and the servers' zone) nor any JVM zone the
        // suite runs in, so that a test passes only if nothing depends on the session's zone. MariaDB has no zone
        // names without its time-zone tables, so it gets the offset; PostgreSQL would read '+09:00' as POSIX, west of
        // Greenwich, so it gets the name. Tokyo has no summer time.
        config.setConnectionInitSql(container.getJdbcUrl().startsWith("jdbc:mariadb") || container.getJdbcUrl().startsWith("jdbc:mysql")
                ? "SET time_zone = '+09:00'"
                : "SET TIME ZONE 'Asia/Tokyo'");
        config.setUsername(container.getUsername());
        config.setPassword(container.getPassword());
        config.setMaximumPoolSize(5); // Max number of connections in the pool
        // Initialize the data source
        dataSource = new HikariDataSource(config);
        // Initialize the data source
        return new HikariDataSource(config);
    }

    private void start() {
        try {
            try (var con = getConnection()) {
                var setup = ClassLoader.getSystemClassLoader().getResourceAsStream("schema.sql");
                if (setup == null) {
                    throw new RuntimeException("Cannot find schema.sql");
                }
                var sql = new String(Streams.readAll(setup));
                executeScript(con, sql);
            }
            populateData(() -> {
                try {
                    return getConnection();
                } catch (SQLException e) {
                    throw new RuntimeException(e);
                }
            });
        } catch (InvocationTargetException | IllegalAccessException | SQLException | IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        if (dataSource == null) {
            container.start();
            dataSource = getDataSource();
            start();
        }
        return dataSource.getConnection();
    }

    @Override
    public void stop() {
        dataSource.close();
    }

    private void executeScript(Connection con, String sql) throws SQLException {
        var lines = sql.split(";");
        try (var statement = con.createStatement()) {
            for (var line : lines) {
                if (!line.isBlank()) {
                    statement.execute(line);
                }
            }
        }
    }
}
