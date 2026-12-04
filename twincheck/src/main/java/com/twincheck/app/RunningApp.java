package com.twincheck.app;

import java.nio.file.Path;
import java.net.URI;

public record RunningApp(AppSpec spec, int port, Process process, Path stdout, Path stderr) {
    public URI baseUri() {
        return URI.create("http://127.0.0.1:" + port);
    }
}
