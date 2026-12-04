package com.twincheck.report;

import com.twincheck.scenario.RecordedExchange;
import com.twincheck.scenario.ScenarioExecutor;
import com.twincheck.scenario.StepResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CoverageBuilderTest {
    @Test
    void buildsObservedEndpointsAndPhases() {
        RecordedExchange ex = new RecordedExchange("s1", "GET", "/api/owners", Map.of(), "", 200, Map.of(), "[]", 10L);
        StepResult step = new StepResult("s1", ex, ex, List.of(), List.of());
        ScenarioExecutor.ScenarioResult sc = new ScenarioExecutor.ScenarioResult("smoke", "desc", List.of(step));

        RunReport report = new RunReport();
        report.setScenarios(List.of(sc));
        report.setDifferences(List.of());
        report.setDatabaseResults(List.of());

        CoverageReport cov = CoverageBuilder.build(report, true);
        assertThat(cov.getEndpoints()).hasSize(1);
        assertThat(cov.getEndpoints().get(0).getMethod()).isEqualTo("GET");
        assertThat(cov.getEndpoints().get(0).getPath()).isEqualTo("/api/owners");
        assertThat(cov.getPhases()).anyMatch(p -> "Phase 1: HTTP differential".equals(p.getPhase()) && "PASS".equals(p.getStatus()));
        assertThat(cov.getDatabase().isSnapshotAllTables()).isTrue();
    }
}
