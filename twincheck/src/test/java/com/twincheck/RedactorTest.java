package com.twincheck;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class RedactorTest {
    private final Redactor redactor = new Redactor();

    @Test
    void redactsPasswordsTokensAndAuthorization() {
        assertThat(redactor.redact("{\"password\":\"hunter2\"}"))
                .isEqualTo("{\"password\":\"" + Redactor.MASK + "\"}");
        assertThat(redactor.redact("--spring.datasource.password=secret123 --server.port=8080"))
                .contains(Redactor.MASK).doesNotContain("secret123");
        assertThat(redactor.redact("Authorization: Bearer abcdefghijklmnop"))
                .contains(Redactor.MASK).doesNotContain("abcdefghijklmnop");
        assertThat(redactor.redact("jdbc:postgresql://host/db?password=s3cr3t"))
                .contains(Redactor.MASK).doesNotContain("s3cr3t");
    }

    @Test
    void leavesOrdinaryEvidenceUntouched() {
        assertThat(redactor.redact("{\"createdAt\":\"2024-01-15 09:30:00\"}"))
                .isEqualTo("{\"createdAt\":\"2024-01-15 09:30:00\"}");
    }

    @Test
    void redactsFilesInPlace() throws Exception {
        Path file = Files.createTempFile("twincheck-redact", ".log");
        Files.writeString(file, "password=topsecret\n", StandardCharsets.UTF_8);
        redactor.redactFiles(file);
        assertThat(Files.readString(file)).contains(Redactor.MASK).doesNotContain("topsecret");
    }
}
