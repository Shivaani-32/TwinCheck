package com.twincheck.db;

import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Exactly one isolated PostgreSQL container per application version. */
public final class PostgresFixture implements AutoCloseable {
    public static final String OLD = "old";
    public static final String NEW = "new";

    private final Map<String, PostgreSQLContainer<?>> containers = new HashMap<>();

    public void start(String image, List<String> scriptPaths) throws IOException {
        start(image, scriptPaths, false);
    }

    public void start(String image, List<String> scriptPaths, boolean sqlEvidenceEnabled) throws IOException {
        for (Path script : scriptPaths.stream().map(Path::of).toList()) {
            if (!Files.isRegularFile(script)) {
                throw new IOException("Database initialization script not found: " + script
                        + " (scripts are resolved from the current working directory)");
            }
        }
        for (String name : List.of(OLD, NEW)) {
            PostgreSQLContainer<?> container = new PostgreSQLContainer<>(DockerImageName.parse(image))
                    .withDatabaseName("bank")
                    .withUsername("bank")
                    .withPassword("bank");
            if (sqlEvidenceEnabled) {
                container.withCommand("postgres", "-c", "shared_preload_libraries=pg_stat_statements",
                        "-c", "pg_stat_statements.track=all");
            }
            container.start();
            try (Connection connection = DriverManager.getConnection(
                    container.getJdbcUrl(), container.getUsername(), container.getPassword())) {
                for (Path script : scriptPaths.stream().map(Path::of).toList()) {
                    ScriptUtils.executeSqlScript(connection, new FileSystemResource(script));
                }
                if (sqlEvidenceEnabled) {
                    try (Statement st = connection.createStatement()) {
                        st.execute("CREATE EXTENSION IF NOT EXISTS pg_stat_statements");
                    } catch (Exception ignored) {
                        // Evidence collector will report unavailability.
                    }
                }
            } catch (Exception e) {
                container.stop();
                throw new IllegalStateException("Failed to initialize database for " + name, e);
            }
            containers.put(name, container);
        }
    }

    /** Rebuild one database from the canonical scripts so every scenario starts identically. */
    public void reset(String name, List<String> scriptPaths) throws IOException {
        PostgreSQLContainer<?> container = containers.get(name);
        if (container == null) {
            throw new IllegalStateException("No PostgreSQL container for " + name);
        }
        try (Connection connection = DriverManager.getConnection(
                container.getJdbcUrl(), container.getUsername(), container.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA public CASCADE");
            statement.execute("CREATE SCHEMA public");
            for (Path script : scriptPaths.stream().map(Path::of).toList()) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(script));
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to reset database for " + name, e);
        }
    }

    public String jdbcUrl(String name) {
        PostgreSQLContainer<?> container = containers.get(name);
        if (container == null) {
            throw new IllegalStateException("No PostgreSQL container for " + name);
        }
        return container.getJdbcUrl();
    }

    @Override
    public void close() {
        containers.values().forEach(PostgreSQLContainer::stop);
        containers.clear();
    }
}
