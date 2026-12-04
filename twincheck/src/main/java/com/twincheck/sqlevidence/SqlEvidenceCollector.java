package com.twincheck.sqlevidence;

import com.twincheck.report.SqlEvidence;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public final class SqlEvidenceCollector {
    private static final String USER = "bank";
    private static final String PASS = "bank";

    public record DbCounters(long xactCommit, long xactRollback, long callsTotal) {}

    public DbCounters snapshotCounters(String jdbcUrl) {
        try (Connection conn = DriverManager.getConnection(jdbcUrl, USER, PASS);
             Statement st = conn.createStatement()) {
            long commits = 0, rollbacks = 0, calls = 0;
            try (ResultSet rs = st.executeQuery(
                    "SELECT xact_commit, xact_rollback FROM pg_stat_database WHERE datname = current_database()")) {
                if (rs.next()) {
                    commits = rs.getLong(1);
                    rollbacks = rs.getLong(2);
                }
            }
            try (ResultSet rs = st.executeQuery("SELECT COALESCE(SUM(calls),0) FROM pg_stat_statements")) {
                if (rs.next()) calls = rs.getLong(1);
            } catch (Exception ignored) {
                // pg_stat_statements not available
            }
            return new DbCounters(commits, rollbacks, calls);
        } catch (Exception e) {
            return new DbCounters(-1, -1, -1);
        }
    }

    public void reset(String jdbcUrl) {
        try (Connection conn = DriverManager.getConnection(jdbcUrl, USER, PASS);
             Statement st = conn.createStatement()) {
            st.execute("SELECT pg_stat_statements_reset()");
        } catch (Exception ignored) {
            // unavailable - evidence will report it
        }
    }

    public SqlEvidence collect(String scenario, String version, String jdbcUrl, DbCounters before) {
        SqlEvidence ev = new SqlEvidence();
        ev.setScenario(scenario);
        ev.setVersion(version);
        ev.setSource("pg_stat_database+pg_stat_statements");
        ev.setLimitations("Passive Postgres-side evidence. Statement ordering is not captured; "
                + "pg_stat_statements provides aggregated query counts/text. Commit/rollback deltas come from "
                + "pg_stat_database and include database-level activity in the measurement window; "
                + "this collector does not claim per-statement commit/rollback attribution. "
                + "Application-internal JDBC transaction boundaries are not directly observable without app instrumentation.");

        DbCounters after = snapshotCounters(jdbcUrl);
        if (before.xactCommit() >= 0 && after.xactCommit() >= 0) {
            ev.setCommitDelta(Math.max(0, after.xactCommit() - before.xactCommit()));
            ev.setRollbackDelta(Math.max(0, after.xactRollback() - before.xactRollback()));
        } else {
            ev.setCommitDelta(-1);
            ev.setRollbackDelta(-1);
        }

        try (Connection conn = DriverManager.getConnection(jdbcUrl, USER, PASS);
             Statement st = conn.createStatement()) {
            List<SqlEvidence.StatementEvidence> statements = new ArrayList<>();
            long totalCalls = 0;
            try (ResultSet rs = st.executeQuery(
                    "SELECT query, calls, total_exec_time, rows FROM pg_stat_statements "
                            + "WHERE query NOT ILIKE '%pg_stat_statements%' "
                            + "AND query NOT ILIKE '%pg_stat_database%' "
                            + "ORDER BY calls DESC, total_exec_time DESC LIMIT 50")) {
                while (rs.next()) {
                    SqlEvidence.StatementEvidence se = new SqlEvidence.StatementEvidence();
                    se.setQuery(rs.getString("query"));
                    se.setCalls(rs.getLong("calls"));
                    se.setTotalTimeMs(Math.round(rs.getDouble("total_exec_time")));
                    se.setRows(rs.getLong("rows"));
                    statements.add(se);
                    totalCalls += se.getCalls();
                }
                ev.setStatements(statements);
                ev.setQueryCountDelta(totalCalls);
                ev.setQueryInstrumentationAvailable(true);
                ev.setAvailable(true);
            } catch (Exception e) {
                // pg_stat_statements unavailable - fall back to commit/rollback only
                ev.setQueryInstrumentationAvailable(false);
                ev.setQueryCountDelta(0);
                ev.setAvailable(before.xactCommit() >= 0);
                if (!ev.isAvailable()) {
                    ev.setSource("unavailable");
                    ev.setLimitations(ev.getLimitations() + " pg_stat_statements unavailable: " + e.getMessage());
                } else {
                    ev.setSource("pg_stat_database");
                    ev.setLimitations(ev.getLimitations() + " pg_stat_statements unavailable; only commit/rollback deltas reported.");
                }
            }
        } catch (Exception e) {
            ev.setQueryInstrumentationAvailable(false);
            ev.setQueryCountDelta(0);
            ev.setAvailable(false);
            ev.setSource("unavailable");
            ev.setLimitations(ev.getLimitations() + " Collection failed: " + e.getMessage());
        }
        return ev;
    }
}
