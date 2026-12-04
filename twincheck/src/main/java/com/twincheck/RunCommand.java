package com.twincheck;

import com.twincheck.app.AppSpec;
import com.twincheck.config.ConfigLoader;
import com.twincheck.config.RunnerConfig;
import com.twincheck.report.RunRequest;
import com.twincheck.report.RunService;
import org.springframework.stereotype.Component;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

@Component
@Command(name = "run", description = "Run scenarios against both versions and compare the evidence")
public final class RunCommand implements Callable<Integer> {
    @Option(names = "--old", required = true, description = "Old application project directory (or jar)")
    private Path oldPath;

    @Option(names = "--new", required = true, description = "New application project directory (or jar)")
    private Path newPath;

    @Option(names = "--scenarios", required = true, description = "YAML scenario file or directory")
    private Path scenarios;

    @Option(names = "--config", description = "Optional YAML runner config (java paths, timeouts, rules)")
    private Path configPath;

    @Option(names = "--old-java", description = "Java executable used to build/run the old version")
    private String oldJava;

    @Option(names = "--new-java", description = "Java executable used to build/run the new version")
    private String newJava;

    @Option(names = "--skip-build", description = "Reuse existing application jars")
    private boolean skipBuild;

    @Option(names = "--report-dir", description = "Override the report output directory")
    private Path reportDir;

    @Option(names = "--adversarial", description = "Generate and run adversarial retry/concurrency/boundary scenarios")
    private boolean adversarial;

    @Option(names = "--adversarial-concurrency", description = "Concurrent requests for adversarial concurrency scenarios")
    private Integer adversarialConcurrency;

    @Option(names = "--adversarial-iterations", description = "Iterations for adversarial concurrency scenarios")
    private Integer adversarialIterations;

    @Option(names = "--migration-aware", description = "Run migration-aware stateful upgrade verification (Phase 4)")
    private boolean migrationAware;

    @Option(names = "--migration-scripts", description = "Migration script file or directory (Phase 4). Can be repeated.")
    private List<Path> migrationScripts;

    @Option(names = "--migration-scripts-dir", description = "Directory containing ordered migration scripts (Phase 4)")
    private Path migrationScriptsDir;

    @Option(names = "--impact-analysis", description = "Generate Phase 5 upgrade impact evidence pack (change inventory + regression correlation)")
    private boolean impactAnalysis;

    @Option(names = "--redis-enabled", description = "Enable Redis Testcontainers and shared-state execution support")
    private boolean redisEnabled;

    @Option(names = "--redis-image", description = "Redis Docker image for state compatibility testing")
    private String redisImage;

    @Option(names = "--redis-ttl-tolerance-seconds", description = "TTL tolerance in seconds for Redis compatibility checks")
    private Integer redisTtlToleranceSeconds;

    @Option(names = "--state-compatibility-scenarios", description = "YAML scenario file or directory for Redis cross-version state compatibility")
    private Path stateCompatibilityScenarios;

    @Option(names = "--redis-regression", description = "Planted Redis regression mode for demo apps: none, bidirectional, directional")
    private String redisRegression;

    @Option(names = "--operational-resilience", description = "Run Phase 7 operational regression attribution and work amplification analysis")
    private boolean operationalResilience;

    @Option(names = "--operational-concurrency", description = "Concurrent workers for operational workload")
    private Integer operationalConcurrency;

    @Option(names = "--operational-warmup-seconds", description = "Warm-up duration before operational measurement")
    private Integer operationalWarmupSeconds;

    @Option(names = "--operational-measurement-seconds", description = "Measurement duration for operational workload")
    private Integer operationalMeasurementSeconds;

    @Option(names = "--operational-repetitions", description = "Repeated operational runs per version")
    private Integer operationalRepetitions;

    @Option(names = "--operational-request-rate", description = "Target request rate per second (0 = unthrottled)")
    private Integer operationalRequestRate;

    @Option(names = "--fail-on-inconclusive", description = "Exit with code 3 when report is inconclusive (CI mode)")
    private boolean failOnInconclusive;

    private final ConfigLoader configLoader;
    private final RunService runService;

    public RunCommand(ConfigLoader configLoader, RunService runService) {
        this.configLoader = configLoader;
        this.runService = runService;
    }

    @Override
    public Integer call() throws Exception {
        RunnerConfig config = configLoader.load(configPath);
        if (oldJava != null) {
            config.setOldJava(oldJava);
        }
        if (newJava != null) {
            config.setNewJava(newJava);
        }
        if (skipBuild) {
            config.setSkipBuild(true);
        }
        if (reportDir != null) {
            config.setReportDirectory(reportDir.toString());
        }
        if (adversarial) {
            config.setGenerateAdversarial(true);
        }
        if (adversarialConcurrency != null) {
            config.setAdversarialConcurrency(adversarialConcurrency);
        }
        if (adversarialIterations != null) {
            config.setAdversarialIterations(adversarialIterations);
        }
        if (migrationAware) {
            config.setMigrationAware(true);
        }
        if (migrationScripts != null && !migrationScripts.isEmpty()) {
            for (Path p : migrationScripts) {
                config.getMigrationScripts().add(p.toString());
            }
        }
        if (migrationScriptsDir != null) {
            config.setMigrationScriptsDirectory(migrationScriptsDir.toString());
        }
        if (impactAnalysis) {
            config.setImpactAnalysis(true);
        }
        if (redisEnabled) {
            config.setRedisEnabled(true);
        }
        if (redisImage != null) {
            config.setRedisImage(redisImage);
        }
        if (redisTtlToleranceSeconds != null) {
            config.setRedisTtlToleranceSeconds(redisTtlToleranceSeconds);
        }
        if (stateCompatibilityScenarios != null) {
            config.getStateCompatibilityScenarios().add(stateCompatibilityScenarios.toString());
        }
        if (redisRegression != null) {
            config.setRedisRegression(redisRegression);
        }
        if (operationalResilience) {
            config.setOperationalResilience(true);
        }
        if (operationalConcurrency != null) {
            config.setOperationalConcurrency(operationalConcurrency);
        }
        if (operationalWarmupSeconds != null) {
            config.setOperationalWarmupSeconds(operationalWarmupSeconds);
        }
        if (operationalMeasurementSeconds != null) {
            config.setOperationalMeasurementSeconds(operationalMeasurementSeconds);
        }
        if (operationalRepetitions != null) {
            config.setOperationalRepetitions(operationalRepetitions);
        }
        if (operationalRequestRate != null) {
            config.setOperationalRequestRatePerSecond(operationalRequestRate);
        }
        List<String> preflight = PreflightValidator.validate(oldPath, newPath, List.of(scenarios), config);
        if (!preflight.isEmpty()) {
            System.err.println("Preflight checks failed. Fix these before running:");
            for (String p : preflight) System.err.println("  - " + p);
            return 1;
        }
        AppSpec oldApp = appSpec("old", oldPath, config.getOldJava());
        AppSpec newApp = appSpec("new", newPath, config.getNewJava());
        var report = runService.run(new RunRequest(oldApp, newApp, List.of(scenarios), config));
        return exitCode(report);
    }

    private int exitCode(com.twincheck.report.RunReport report) {
        if (report == null) return 1;
        boolean regression = report.getSummary() != null && report.getSummary().regressionDetected();
        int diffCount = report.getSummary() != null ? report.getSummary().differenceCount() : 0;
        boolean unsafe = report.getFinalAssessment() != null
                && "UNSAFE".equalsIgnoreCase(report.getFinalAssessment().getOverallUpgradeVerdict());
        boolean migFail = report.getFinalAssessment() != null
                && "FAIL".equalsIgnoreCase(report.getFinalAssessment().getMigrationExecution());
        boolean opFail = report.getOperationalResilience() != null
                && report.getOperationalResilience().isEnabled()
                && report.getOperationalResilience().getVerdict() != null
                && "FAIL".equalsIgnoreCase(report.getOperationalResilience().getVerdict().name());
        if (regression || diffCount > 0 || unsafe || migFail || opFail) {
            return 2;
        }
        boolean opInconclusive = report.getOperationalResilience() != null
                && report.getOperationalResilience().isEnabled()
                && report.getOperationalResilience().getVerdict() != null
                && ("INCONCLUSIVE".equalsIgnoreCase(report.getOperationalResilience().getVerdict().name())
                    || "UNAVAILABLE".equalsIgnoreCase(report.getOperationalResilience().getVerdict().name()));
        if (failOnInconclusive && opInconclusive) {
            return 3;
        }
        return 0;
    }

    private AppSpec appSpec(String role, Path path, String javaExecutable) {
        Path absolute = path.toAbsolutePath().normalize();
        if (!Files.exists(absolute)) {
            throw new IllegalArgumentException(role + " application path does not exist: " + absolute);
        }
        if (Files.isRegularFile(absolute)) {
            String name = absolute.getFileName().toString();
            if (!name.endsWith(".jar")) {
                throw new IllegalArgumentException(role + " path must be a project directory or a jar: " + absolute);
            }
            return new AppSpec(role, absolute.getParent(), javaExecutable,
                    name.substring(0, name.length() - 4));
        }
        return new AppSpec(role, absolute, javaExecutable, absolute.getFileName().toString());
    }
}
