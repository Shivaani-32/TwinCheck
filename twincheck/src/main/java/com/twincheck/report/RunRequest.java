package com.twincheck.report;

import com.twincheck.app.AppSpec;
import com.twincheck.config.RunnerConfig;

import java.nio.file.Path;
import java.util.List;

public record RunRequest(AppSpec oldApp, AppSpec newApp, List<Path> scenarios,
                         RunnerConfig config) {
}
