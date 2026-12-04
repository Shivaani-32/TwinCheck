package com.twincheck.report;

import java.util.ArrayList;
import java.util.List;

/** Explicit capability flags: what TwinCheck supports in this build/run. */
public final class CapabilityReport {
    private List<Capability> capabilities = new ArrayList<>();

    public List<Capability> getCapabilities() { return capabilities; }
    public void setCapabilities(List<Capability> capabilities) { this.capabilities = capabilities; }

    public static final class Capability {
        private String name;
        private String status; // SUPPORTED, EXPERIMENTAL, NOT_SUPPORTED
        private String detail;

        public Capability() {}
        public Capability(String name, String status, String detail) {
            this.name = name; this.status = status; this.detail = detail;
        }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDetail() { return detail; }
        public void setDetail(String detail) { this.detail = detail; }
    }

    public static CapabilityReport defaults() {
        CapabilityReport r = new CapabilityReport();
        r.capabilities.add(new Capability("PostgreSQL/Testcontainers", "SUPPORTED", "Isolated per-version PostgreSQL containers with snapshot/reset."));
        r.capabilities.add(new Capability("Redis state compatibility", "SUPPORTED", "Redis 7 Testcontainers shared-state compatibility checks (Phase 6A)."));
        r.capabilities.add(new Capability("HTTP differential testing", "SUPPORTED", "Scenario replay and HTTP response comparison."));
        r.capabilities.add(new Capability("DB end-state comparison", "SUPPORTED", "Typed snapshot and row-level DB diff."));
        r.capabilities.add(new Capability("Migration-aware SQL scripts", "SUPPORTED", "Built-in SQL script migration executor; other executors require adapters."));
        r.capabilities.add(new Capability("OpenAPI/contract diff", "SUPPORTED", "Standalone contract-diff command (MVP structural diff)."));
        r.capabilities.add(new Capability("Kafka", "NOT_SUPPORTED", "No Kafka adapter in this build. Requires Testcontainers Kafka, topic capture, and message equivalence semantics."));
        r.capabilities.add(new Capability("MongoDB", "NOT_SUPPORTED", "No MongoDB adapter in this build. Requires Testcontainers Mongo, collection snapshot/diff semantics."));
        r.capabilities.add(new Capability("External HTTP/API mocks", "NOT_SUPPORTED", "No outbound dependency mock/record-replay adapter in this build."));
        r.capabilities.add(new Capability("RabbitMQ/JMS", "NOT_SUPPORTED", "No messaging adapter in this build."));
        return r;
    }
}
