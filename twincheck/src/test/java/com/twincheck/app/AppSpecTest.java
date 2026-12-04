package com.twincheck.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AppSpecTest {
    @Test
    void jarReturnsExpectedWhenPresent(@TempDir Path dir) throws Exception {
        Path target = Files.createDirectories(dir.resolve("target"));
        Path expected = Files.createFile(target.resolve("myapp.jar"));
        AppSpec spec = new AppSpec("old", dir, "java", "myapp");
        assertThat(spec.jar()).isEqualTo(expected);
    }

    @Test
    void jarAutoDetectsSingleJarWhenExpectedMissing(@TempDir Path dir) throws Exception {
        Path target = Files.createDirectories(dir.resolve("target"));
        Path actual = Files.createFile(target.resolve("spring-petclinic-rest-3.2.1.jar"));
        Files.createFile(target.resolve("spring-petclinic-rest-3.2.1.jar.original"));
        AppSpec spec = new AppSpec("old", dir, "java", "petclinic-rest-v3");
        assertThat(spec.jar()).isEqualTo(actual);
    }

    @Test
    void jarFallsBackToExpectedWhenNoJarFound(@TempDir Path dir) {
        AppSpec spec = new AppSpec("old", dir, "java", "missing");
        assertThat(spec.jar()).isEqualTo(dir.resolve("target/missing.jar"));
    }
}
