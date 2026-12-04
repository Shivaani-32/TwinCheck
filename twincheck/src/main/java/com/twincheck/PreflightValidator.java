package com.twincheck;

import com.twincheck.config.RunnerConfig;
import com.twincheck.scenario.ScenarioLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Fail-fast checks before a run starts. Returns human-readable problems. */
public final class PreflightValidator {
    private PreflightValidator() {}

    public static List<String> validate(Path oldDir, Path newDir, List<Path> scenarioPaths, RunnerConfig config) {
        List<String> problems = new ArrayList<>();
        requireDir(oldDir, "old app directory", problems);
        requireDir(newDir, "new app directory", problems);
        checkJava(config.getOldJava(), "old-java", problems);
        checkJava(config.getNewJava(), "new-java", problems);
        validateScenarios(scenarioPaths, problems);
        validateScripts(config.getDatabaseScripts(), "database-scripts", problems);
        validateScripts(config.getOldDatabaseScripts(), "old-database-scripts", problems);
        validateScripts(config.getMigrationScripts(), "migration-scripts", problems);
        if (config.isMigrationAware() && (config.getMigrationScripts() == null || config.getMigrationScripts().isEmpty())) {
            problems.add("migration-aware is true but no migration-scripts configured.");
        }
        if (!config.isSkipBuild()) {
            if (!isOnPath("mvn") && !Files.isExecutable(oldDir.resolve("mvnw")) && !Files.isExecutable(newDir.resolve("mvnw"))) {
                problems.add("Maven not found on PATH and no mvnw in app dirs. Install Maven or use --skip-build with prebuilt jars.");
            }
        } else {
            checkJar(oldDir, "old", problems);
            checkJar(newDir, "new", problems);
        }
        if (!dockerAvailable()) {
            problems.add("Docker does not appear available/running. TwinCheck uses Testcontainers; start Docker Desktop and retry.");
        }
        return problems;
    }

    private static void validateScenarios(List<Path> scenarioPaths, List<String> problems) {
        if (scenarioPaths == null || scenarioPaths.isEmpty()) {
            problems.add("No scenario files provided. Pass --scenarios <file.yaml>.");
            return;
        }
        ScenarioLoader loader = new ScenarioLoader();
        for (Path p : scenarioPaths) {
            if (p == null || !Files.isRegularFile(p)) {
                problems.add("Scenario file not found: " + p);
                continue;
            }
            try {
                loader.loadAll(p);
            } catch (Exception e) {
                problems.add("Invalid scenario YAML " + p + ": " + rootMessage(e));
            }
        }
    }

    private static void validateScripts(List<String> scripts, String label, List<String> problems) {
        if (scripts == null) return;
        for (String s : scripts) {
            if (s == null || s.isBlank()) continue;
            Path p = Path.of(s);
            if (p.isAbsolute()) {
                if (!Files.exists(p)) problems.add(label + " path not found: " + s);
                else if (Files.isRegularFile(p) && !Files.isReadable(p)) problems.add(label + " not readable: " + s);
                else if (Files.isDirectory(p)) { /* directory of scripts is allowed */ }
            }
        }
    }

    private static void requireDir(Path dir, String label, List<String> problems) {
        if (dir == null || !Files.isDirectory(dir)) problems.add("Missing " + label + ": " + dir);
    }

    private static void checkJava(String java, String label, List<String> problems) {
        if (java == null || java.isBlank()) return;
        Path p = Path.of(java);
        if (!Files.exists(p)) problems.add(label + " not found: " + java);
        else if (!Files.isExecutable(p)) problems.add(label + " is not executable: " + java);
    }

    private static void checkJar(Path dir, String label, List<String> problems) {
        if (dir == null || !Files.isDirectory(dir)) return;
        Path target = dir.resolve("target");
        if (!Files.isDirectory(target)) { problems.add("No target/ directory for " + label + " app: " + dir + " (build first or remove --skip-build)"); return; }
        try (var s = Files.list(target)) {
            boolean any = s.anyMatch(p -> p.getFileName().toString().endsWith(".jar") && !p.toString().endsWith(".original"));
            if (!any) problems.add("No jar found in " + target + " for " + label + " app. Build first or remove --skip-build.");
        } catch (IOException ignored) {}
    }

    private static boolean isOnPath(String cmd) {
        try {
            Process p = new ProcessBuilder("sh", "-c", "command -v " + cmd).redirectErrorStream(true).start();
            return p.waitFor() == 0;
        } catch (Exception e) { return false; }
    }

    private static boolean dockerAvailable() {
        try {
            Process p = new ProcessBuilder("docker", "info").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            boolean done = p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);
            return done && p.exitValue() == 0;
        } catch (Exception e) { return false; }
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return t.getMessage() == null ? e.toString() : t.getMessage();
    }
}
