package com.twincheck;

import com.twincheck.report.ReproBundleService;
import org.springframework.stereotype.Component;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

@Component
@Command(name = "bundle", description = "Create a redacted reproducibility bundle from a TwinCheck report directory")
public final class BundleCommand implements Callable<Integer> {
    @Option(names = "--run", required = true, description = "Report run directory containing report.json")
    private Path runDir;

    @Option(names = "--out", description = "Output zip path (default: <run-dir>/<runId>-repro-bundle.zip)")
    private Path out;

    @Option(names = "--config", description = "Optional config file to include in the bundle (redacted)")
    private Path config;

    @Option(names = "--scenarios", description = "Optional scenario file/directory to include (can be repeated)")
    private List<Path> scenarios;

    private final ReproBundleService bundleService;

    public BundleCommand(ReproBundleService bundleService) {
        this.bundleService = bundleService;
    }

    @Override
    public Integer call() throws Exception {
        Path zip = bundleService.bundle(runDir, out, config, scenarios);
        System.out.println("Repro bundle written: " + zip.toAbsolutePath());
        System.out.println("Review contents before sharing; text files were redacted by TwinCheck rules.");
        return 0;
    }
}
