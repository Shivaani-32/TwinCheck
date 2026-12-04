package com.twincheck;

import com.twincheck.generate.ScenarioGenerationService;
import org.springframework.stereotype.Component;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

@Component
@Command(name = "generate-scenarios", description = "Generate draft TwinCheck scenarios from OpenAPI or Spring controllers (review required)")
public final class GenerateScenariosCommand implements Callable<Integer> {
    @Option(names = "--openapi", description = "OpenAPI spec file (JSON/YAML)")
    private Path openapi;

    @Option(names = "--app", description = "Spring Boot app source directory for best-effort controller scan")
    private Path appDir;

    @Option(names = "--out", required = true, description = "Output directory for generated draft scenarios")
    private Path outDir;

    private final ScenarioGenerationService service;

    public GenerateScenariosCommand(ScenarioGenerationService service) {
        this.service = service;
    }

    @Override
    public Integer call() throws Exception {
        if (openapi == null && appDir == null) {
            System.err.println("Provide --openapi and/or --app.");
            return 2;
        }
        int total = 0;
        if (openapi != null) {
            List<Path> written = service.generateFromOpenApi(openapi, outDir);
            total += written.size();
            System.out.println("Generated " + written.size() + " draft scenario(s) from OpenAPI: " + openapi);
        }
        if (appDir != null) {
            List<Path> written = service.generateFromSpringApp(appDir, outDir);
            total += written.size();
            System.out.println("Generated " + written.size() + " draft scenario(s) from app scan: " + appDir);
        }
        System.out.println("Output: " + outDir.toAbsolutePath().normalize());
        System.out.println("Review required: generated scenarios are drafts with TODO placeholders.");
        return total > 0 ? 0 : 2;
    }
}
