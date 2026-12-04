package com.twincheck.scenario;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

@Component
public final class ScenarioLoader {
    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private final ObjectMapper mapper = new ObjectMapper(new YAMLFactory());

    public Scenario load(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Scenario file not found: " + path);
        }
        Scenario scenario = mapper.readValue(path.toFile(), Scenario.class);
        if (scenario.getName() == null || scenario.getName().isBlank()) {
            throw new IllegalArgumentException("Scenario has no name: " + path);
        }
        if (scenario.getSteps() == null || scenario.getSteps().isEmpty()) {
            throw new IllegalArgumentException("Scenario has no steps: " + path);
        }
        for (Scenario.ScenarioStep step : scenario.getSteps()) {
            if (step.getName() == null || step.getRequest() == null) {
                throw new IllegalArgumentException("Step missing name/request in " + path);
            }
            String method = step.getRequest().getMethod();
            if (method == null || !METHODS.contains(method.toUpperCase())) {
                throw new IllegalArgumentException("Unsupported HTTP method in " + path + ": " + method);
            }
            step.getRequest().setMethod(method.toUpperCase());
            if (step.getRequest().getPath() == null || !step.getRequest().getPath().startsWith("/")) {
                throw new IllegalArgumentException("Step path must start with '/': " + step.getName());
            }
            if (step.getTarget() != null && !step.getTarget().isBlank()) {
                String target = step.getTarget().trim().toLowerCase();
                if (!Set.of("old", "new", "writer", "reader").contains(target)) {
                    throw new IllegalArgumentException("Step target must be 'old', 'new', 'writer', or 'reader': " + step.getName());
                }
                step.setTarget(target);
            }
        }
        return scenario;
    }

    public List<Scenario> loadAll(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            try (var stream = Files.list(path)) {
                return stream.filter(p -> p.toString().endsWith(".yaml") || p.toString().endsWith(".yml"))
                        .sorted().map(p -> {
                            try {
                                return load(p);
                            } catch (IOException e) {
                                throw new IllegalStateException(e);
                            }
                        }).toList();
            }
        }
        return List.of(load(path));
    }
}
