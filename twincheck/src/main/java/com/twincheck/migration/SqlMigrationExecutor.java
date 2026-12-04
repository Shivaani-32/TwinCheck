package com.twincheck.migration;

import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Executes ordered SQL migration scripts against an isolated upgrade database. */
@Component
public final class SqlMigrationExecutor implements MigrationExecutor {
    public static final String HISTORY_TABLE = "twincheck_migration_history";

    @Override
    public String id() {
        return "sql";
    }

    @Override
    public MigrationExecutionResult execute(MigrationRequest request) {
        MigrationExecutionResult result = new MigrationExecutionResult();
        result.setExecutor(id());
        result.setTargetJdbcUrl(request.targetJdbcUrl());
        long started = System.currentTimeMillis();
        List<MigrationScriptResult> scriptResults = new ArrayList<>();
        result.setScripts(scriptResults);

        try {
            validateRequest(request);
            List<Path> scripts = expandScripts(request.scripts());
            if (scripts.isEmpty()) {
                throw new IllegalArgumentException("No migration scripts resolved from " + request.scripts());
            }
            try (Connection connection = DriverManager.getConnection(
                    request.targetJdbcUrl(), request.username(), request.password())) {
                connection.setAutoCommit(true);
                ensureHistoryTable(connection);
                for (int i = 0; i < scripts.size(); i++) {
                    Path script = scripts.get(i);
                    long s = System.currentTimeMillis();
                    String error = null;
                    boolean ok = true;
                    try {
                        ScriptUtils.executeSqlScript(connection, new FileSystemResource(script));
                    } catch (Exception e) {
                        ok = false;
                        error = rootMessage(e);
                    }
                    long duration = System.currentTimeMillis() - s;
                    MigrationScriptResult sr = new MigrationScriptResult(
                            script.toAbsolutePath().normalize().toString(), i + 1, duration, ok, error);
                    scriptResults.add(sr);
                    recordHistory(connection, sr);
                    if (!ok) {
                        result.setSuccess(false);
                        result.setError("Migration failed at script " + script.getFileName() + ": " + error);
                        break;
                    }
                }
                if (scriptResults.stream().allMatch(MigrationScriptResult::success)) {
                    result.setSuccess(true);
                }
            }
        } catch (Exception e) {
            result.setSuccess(false);
            result.setError(rootMessage(e));
        }
        result.setTotalDurationMs(System.currentTimeMillis() - started);
        return result;
    }

    private void validateRequest(MigrationRequest request) {
        if (request.targetJdbcUrl() == null || request.targetJdbcUrl().isBlank()) {
            throw new IllegalArgumentException("Migration target JDBC URL is required");
        }
        if (request.forbiddenJdbcUrl() != null
                && normalizeJdbc(request.targetJdbcUrl()).equals(normalizeJdbc(request.forbiddenJdbcUrl()))) {
            throw new IllegalArgumentException(
                    "Refusing to execute migration against the protected old reference database: "
                            + request.targetJdbcUrl());
        }
    }

    private String normalizeJdbc(String url) {
        return url == null ? "" : url.trim();
    }

    private List<Path> expandScripts(List<Path> inputs) throws IOException {
        List<Path> scripts = new ArrayList<>();
        for (Path input : inputs) {
            if (input == null) continue;
            Path p = input.toAbsolutePath().normalize();
            if (Files.isDirectory(p)) {
                try (Stream<Path> stream = Files.list(p)) {
                    stream.filter(Files::isRegularFile)
                            .filter(f -> f.getFileName().toString().toLowerCase().endsWith(".sql"))
                            .sorted(Comparator.comparing(f -> f.getFileName().toString()))
                            .forEach(scripts::add);
                }
            } else if (Files.isRegularFile(p)) {
                scripts.add(p);
            } else {
                throw new IOException("Migration script path not found: " + p);
            }
        }
        return scripts;
    }

    private void ensureHistoryTable(Connection connection) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS " + HISTORY_TABLE + " ("
                    + "id SERIAL PRIMARY KEY, "
                    + "script TEXT NOT NULL, "
                    + "execution_order INT NOT NULL, "
                    + "executed_at TIMESTAMPTZ NOT NULL, "
                    + "duration_ms BIGINT NOT NULL, "
                    + "success BOOLEAN NOT NULL, "
                    + "error TEXT)");
        }
    }

    private void recordHistory(Connection connection, MigrationScriptResult sr) {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO " + HISTORY_TABLE
                        + "(script, execution_order, executed_at, duration_ms, success, error) VALUES (?,?,?,?,?,?)")) {
            ps.setString(1, sr.script());
            ps.setInt(2, sr.order());
            ps.setTimestamp(3, java.sql.Timestamp.from(Instant.now()));
            ps.setLong(4, sr.durationMs());
            ps.setBoolean(5, sr.success());
            ps.setString(6, sr.error());
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // History recording should not mask the actual migration outcome.
        }
    }

    private String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String msg = t.getMessage();
        return msg == null || msg.isBlank() ? t.getClass().getSimpleName() : t.getClass().getSimpleName() + ": " + msg;
    }
}
