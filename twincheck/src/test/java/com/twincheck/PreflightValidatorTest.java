package com.twincheck;

import com.twincheck.config.RunnerConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PreflightValidatorTest {
    @Test
    void reportsMissingDirsAndScenario(@TempDir Path dir) {
        RunnerConfig cfg = new RunnerConfig();
        cfg.setSkipBuild(true);
        List<String> problems = PreflightValidator.validate(dir.resolve("missing-old"), dir.resolve("missing-new"), List.of(), cfg);
        assertThat(problems).anyMatch(p -> p.contains("Missing old app directory"));
        assertThat(problems).anyMatch(p -> p.contains("Missing new app directory"));
        assertThat(problems).anyMatch(p -> p.contains("No scenario files provided"));
    }

    @Test
    void reportsMissingJarWhenSkipBuild(@TempDir Path dir) throws Exception {
        Path old = Files.createDirectories(dir.resolve("old"));
        Path neu = Files.createDirectories(dir.resolve("new"));
        Files.createDirectories(old.resolve("target"));
        Files.createDirectories(neu.resolve("target"));
        Path scenario = Files.writeString(dir.resolve("s.yaml"), "name: s\nsteps: []\n");
        RunnerConfig cfg = new RunnerConfig();
        cfg.setSkipBuild(true);
        List<String> problems = PreflightValidator.validate(old, neu, List.of(scenario), cfg);
        assertThat(problems).anyMatch(p -> p.contains("No jar found") && p.contains("old"));
    }
}
