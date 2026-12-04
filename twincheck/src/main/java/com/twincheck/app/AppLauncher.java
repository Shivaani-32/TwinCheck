package com.twincheck.app;

import com.twincheck.Redactor;
import com.twincheck.config.RunnerConfig;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Builds, starts, waits for readiness and stops one application version. */
@Component
public final class AppLauncher {
    private static final String DB_USER = "bank";
    private static final String DB_PASSWORD = "bank"; // redacted from all captured logs

    private final Redactor redactor;

    public AppLauncher(Redactor redactor) {
        this.redactor = redactor;
    }

    public void build(AppSpec spec, RunnerConfig config, Path logFile) throws IOException, InterruptedException {
        build(spec, config, logFile, List.of());
    }

    public void build(AppSpec spec, RunnerConfig config, Path logFile, List<String> extraMavenArgs)
            throws IOException, InterruptedException {
        if (config.isSkipBuild() && Files.isRegularFile(spec.jar())) {
            return;
        }
        Files.createDirectories(logFile.getParent());
        List<String> command = new ArrayList<>(List.of("mvn", "-B", "-q", "-f", spec.directory().resolve("pom.xml").toString(),
                "clean", "package", "-DskipTests"));
        if (extraMavenArgs != null) {
            command.addAll(extraMavenArgs);
        }
        ProcessBuilder builder = new ProcessBuilder(command).directory(spec.directory().toFile());
        builder.environment().put("JAVA_HOME", javaHome(spec.javaExecutable()));
        builder.redirectErrorStream(true);
        builder.redirectOutput(logFile.toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(config.getBuildTimeoutSeconds(), TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
        }
        redactor.redactFiles(logFile);
        if (!finished || process.exitValue() != 0) {
            throw new IllegalStateException("Build failed for " + spec.name()
                    + " (see " + logFile + ")");
        }
        if (!Files.isRegularFile(spec.jar())) {
            throw new IllegalStateException("Build produced no jar for " + spec.name()
                    + ": expected " + spec.jar());
        }
    }

    public RunningApp start(AppSpec spec, String jdbcUrl, RunnerConfig config, Path logsDir)
            throws IOException, InterruptedException {
        return start(spec, jdbcUrl, config, logsDir, List.of());
    }

    public RunningApp start(AppSpec spec, String jdbcUrl, RunnerConfig config, Path logsDir, List<String> extraArgs)
            throws IOException, InterruptedException {
        Files.createDirectories(logsDir);
        int port = freePort();
        Path stdout = logsDir.resolve(spec.name() + ".stdout.log");
        Path stderr = logsDir.resolve(spec.name() + ".stderr.log");
        List<String> command = new ArrayList<>(List.of(
                spec.javaExecutable(), "-jar", spec.jar().toString(),
                "--server.address=127.0.0.1",
                "--server.port=" + port,
                "--spring.datasource.url=" + jdbcUrl,
                "--spring.datasource.username=" + DB_USER,
                "--spring.datasource.password=" + DB_PASSWORD,
                "--spring.sql.init.mode=never",
                "--management.endpoints.web.exposure.include=health",
                "--spring.main.banner-mode=off"));
        if (extraArgs != null) {
            command.addAll(extraArgs);
        }
        ProcessBuilder builder = new ProcessBuilder(command).directory(spec.directory().toFile());
        builder.redirectOutput(stdout.toFile());
        builder.redirectError(stderr.toFile());
        Process process = builder.start();
        RunningApp app = new RunningApp(spec, port, process, stdout, stderr);
        try {
            awaitReady(app, config.getReadinessTimeoutSeconds());
        } catch (RuntimeException | InterruptedException e) {
            stop(app);
            throw e;
        }
        return app;
    }

    public void stop(RunningApp app) {
        if (app == null) {
            return;
        }
        Process process = app.process();
        if (process.isAlive()) {
            process.destroy();
            try {
                if (!process.waitFor(10, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(10, TimeUnit.SECONDS);
                }
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
        try {
            redactor.redactFiles(app.stdout(), app.stderr());
        } catch (IOException e) {
            System.err.println("WARNING: could not redact logs for " + app.spec().name() + ": " + e.getMessage());
        }
    }

    private void awaitReady(RunningApp app, int timeoutSeconds) throws InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        URI health = app.baseUri().resolve("/actuator/health");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < deadline) {
            if (!app.process().isAlive()) {
                throw new IllegalStateException(app.spec().name() + " exited before becoming ready");
            }
            try {
                HttpResponse<String> response = client.send(
                        HttpRequest.newBuilder(health).timeout(Duration.ofSeconds(2)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    return;
                }
            } catch (IOException ignored) {
                // not listening yet
            }
            Thread.sleep(250);
        }
        throw new IllegalStateException(app.spec().name() + " did not become ready within "
                + timeoutSeconds + "s");
    }

    public static int freePort() throws IOException {
        try (var socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private String javaHome(String javaExecutable) {
        Path executable = Path.of(javaExecutable);
        if (executable.getParent() != null && executable.getParent().getParent() != null) {
            return executable.toAbsolutePath().getParent().getParent().toString();
        }
        return System.getProperty("java.home");
    }
}
