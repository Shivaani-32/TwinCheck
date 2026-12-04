package com.twincheck;

import org.springframework.stereotype.Component;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

@Component
@Command(name = "twincheck", mixinStandardHelpOptions = true, version = "twincheck 0.1.0 (Phase 3)",
        description = "Differential stateful verifier for Spring Boot upgrades")
public final class TwinCheckCommand implements Runnable {
    @Spec
    private CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(System.out);
    }
}
