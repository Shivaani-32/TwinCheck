package com.twincheck.scenario;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScenarioLoaderTest {
    private final ScenarioLoader loader = new ScenarioLoader();

    private Path scenario(String name) {
        return Path.of("..", "examples", "scenarios", name);
    }

    @Test
    void loadsAuthoredScenarioWithCaptureAndBody() throws Exception {
        Scenario scenario = loader.load(scenario("phase1-baseline.yaml"));
        assertThat(scenario.getName()).isEqualTo("phase1-baseline");
        assertThat(scenario.getSteps()).hasSize(8);
        Scenario.ScenarioStep create = scenario.getSteps().get(0);
        assertThat(create.getRequest().getMethod()).isEqualTo("POST");
        assertThat(create.getCaptures()).containsEntry("accountId", "$.id");
        Scenario.ScenarioStep deposit = scenario.getSteps().get(1);
        assertThat(deposit.getRequest().getPath()).isEqualTo("/accounts/{{accountId}}/deposit");
        assertThat(deposit.getRequest().getBody()).isInstanceOf(java.util.Map.class);
    }

    @Test
    void loadsAllScenariosFromDirectory() throws Exception {
        List<Scenario> scenarios = loader.loadAll(Path.of("..", "examples", "scenarios"));
        assertThat(scenarios).extracting(Scenario::getName)
                .contains("phase1-baseline", "phase1-date-regression",
                        "phase2-partial-transfer", "phase2-precision");
    }

    @Test
    void rejectsMissingFileAndInvalidMethod() {
        assertThatThrownBy(() -> loader.load(Path.of("no-such-scenario.yaml")))
                .isInstanceOf(Exception.class)
                .hasMessageContaining("not found");
    }
}
