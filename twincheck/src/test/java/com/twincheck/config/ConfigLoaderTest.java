package com.twincheck.config;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigLoaderTest {
    private final ConfigLoader loader = new ConfigLoader();

    @Test
    void defaultsAreExplicit() throws Exception {
        RunnerConfig config = loader.load(null);
        assertThat(config.getPostgresImage()).isEqualTo("postgres:16");
        assertThat(config.getIgnoredHeaders()).contains("Date", "Server");
        assertThat(config.getIgnoredJsonPaths()).isEmpty();
        assertThat(config.getIdMappings()).isEmpty();
        assertThat(config.getDatabaseScripts()).containsExactly(
                "demo/shared/schema.sql", "demo/shared/data.sql");
        assertThat(config.isSnapshotAllTables()).isTrue();
        assertThat(config.getSnapshotTables()).contains("accounts", "transactions", "payments",
                "transaction_tags");
        assertThat(config.getTablePrimaryKeys().get("transaction_tags"))
                .containsExactly("transaction_id", "tag");
        assertThat(config.isOperationalResilience()).isFalse();
        assertThat(config.getOperationalConcurrency()).isEqualTo(4);
        assertThat(config.getOperationalWarmupSeconds()).isEqualTo(5);
        assertThat(config.getOperationalMeasurementSeconds()).isEqualTo(15);
        assertThat(config.getOperationalRepetitions()).isEqualTo(1);
        assertThat(config.getOperationalMeasurementCategories()).contains("HTTP", "JVM_RESOURCES", "DATABASE", "DOWNSTREAM");
    }

    @Test
    void loadsKebabCaseYamlAndKeepsUnspecifiedDefaults() throws Exception {
        Path file = Files.createTempFile("twincheck-config", ".yaml");
        Files.writeString(file, "postgres-image: postgres:16\nreadiness-timeout-seconds: 12\n"
                + "ignored-json-paths:\n  - $.createdAt\n", StandardCharsets.UTF_8);
        RunnerConfig config = loader.load(file);
        assertThat(config.getPostgresImage()).isEqualTo("postgres:16");
        assertThat(config.getReadinessTimeoutSeconds()).isEqualTo(12);
        assertThat(config.getIgnoredJsonPaths()).containsExactly("$.createdAt");
        assertThat(config.getBuildTimeoutSeconds()).isEqualTo(300);
    }
}
