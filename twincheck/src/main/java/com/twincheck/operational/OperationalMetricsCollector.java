package com.twincheck.operational;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twincheck.app.RunningApp;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

public final class OperationalMetricsCollector {
    private final ActuatorMetricsCollector actuator;
    private final String dbUser = "bank";
    private final String dbPassword = "bank";

    public OperationalMetricsCollector(ObjectMapper mapper) {
        this.actuator = new ActuatorMetricsCollector(mapper);
    }

    public Snapshot capture(RunningApp app, String jdbcUrl) {
        Snapshot s = new Snapshot();
        s.actuator = actuator.snapshot(app);
        s.db = captureDb(jdbcUrl);
        s.capturedAtMs = System.currentTimeMillis();
        return s;
    }

    private DbSnapshot captureDb(String jdbcUrl) {
        DbSnapshot db = new DbSnapshot();
        try (Connection c = DriverManager.getConnection(jdbcUrl, dbUser, dbPassword);
             Statement st = c.createStatement()) {
            db.available = true;
            db.xactCommit = queryDouble(st, "SELECT xact_commit::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.xactRollback = queryDouble(st, "SELECT xact_rollback::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.tupReturned = queryDouble(st, "SELECT tup_returned::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.tupFetched = queryDouble(st, "SELECT tup_fetched::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.tupInserted = queryDouble(st, "SELECT tup_inserted::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.tupUpdated = queryDouble(st, "SELECT tup_updated::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.tupDeleted = queryDouble(st, "SELECT tup_deleted::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.conflicts = queryDouble(st, "SELECT conflicts::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.deadlocks = queryDouble(st, "SELECT deadlocks::float8 FROM pg_stat_database WHERE datname = current_database()");
            db.tempFiles = queryDouble(st, "SELECT temp_files::float8 FROM pg_stat_database WHERE datname = current_database()");
            // pg_stat_statements - optional
            try {
                db.pgStatStatementsAvailable = true;
                db.statementCalls = queryDouble(st, "SELECT COALESCE(SUM(calls),0)::float8 FROM pg_stat_statements");
                db.statementTotalTimeMs = queryDouble(st, "SELECT COALESCE(SUM(total_exec_time), SUM(total_time), 0)::float8 FROM pg_stat_statements");
                db.statementRows = queryDouble(st, "SELECT COALESCE(SUM(rows),0)::float8 FROM pg_stat_statements");
            } catch (Exception e) {
                db.pgStatStatementsAvailable = false;
                db.statementCalls = null;
                db.statementTotalTimeMs = null;
                db.statementRows = null;
            }
        } catch (Exception e) {
            db.available = false;
            db.error = e.getMessage();
        }
        return db;
    }

    private static Double queryDouble(Statement st, String sql) {
        try (ResultSet rs = st.executeQuery(sql)) {
            if (rs.next()) {
                double v = rs.getDouble(1);
                return rs.wasNull() ? null : v;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    public static final class Snapshot {
        public long capturedAtMs;
        public ActuatorMetricsCollector.Snapshot actuator;
        public DbSnapshot db;
    }

    public static final class DbSnapshot {
        public boolean available;
        public String error;
        public boolean pgStatStatementsAvailable;
        public Double xactCommit;
        public Double xactRollback;
        public Double tupReturned;
        public Double tupFetched;
        public Double tupInserted;
        public Double tupUpdated;
        public Double tupDeleted;
        public Double conflicts;
        public Double deadlocks;
        public Double tempFiles;
        public Double statementCalls;
        public Double statementTotalTimeMs;
        public Double statementRows;
    }
}
