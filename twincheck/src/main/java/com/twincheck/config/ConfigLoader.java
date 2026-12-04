package com.twincheck.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

@Component
public final class ConfigLoader {
    private final ObjectMapper mapper = new ObjectMapper(new YAMLFactory())
            .setPropertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE);

    public RunnerConfig load(Path optionalConfig) throws IOException {
        RunnerConfig config = new RunnerConfig();
        if (optionalConfig == null) {
            return config;
        }
        if (!Files.isRegularFile(optionalConfig)) {
            throw new IOException("Config file not found: " + optionalConfig);
        }
        try {
            return mapper.readValue(optionalConfig.toFile(), RunnerConfig.class);
        } catch (UnrecognizedPropertyException e) {
            String known = e.getKnownPropertyIds() == null ? "" : e.getKnownPropertyIds().stream()
                    .map(String::valueOf).sorted().collect(Collectors.joining(", "));
            String msg = "Unknown config key '" + e.getPropertyName() + "' in " + optionalConfig
                    + ". Check spelling/key name. Known keys: " + known;
            throw new IOException(msg, e);
        }
    }
}
