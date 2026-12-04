package com.twincheck.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** One version under test: its source directory and the JVM used to build/run it. */
public record AppSpec(String name, Path directory, String javaExecutable, String jarName) {
    public Path jar() {
        Path expected = directory.resolve("target").resolve(jarName + ".jar");
        if (Files.isRegularFile(expected)) return expected;
        Path target = directory.resolve("target");
        if (!Files.isDirectory(target)) return expected;
        try (Stream<Path> s = Files.list(target)) {
            List<Path> jars = s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return !n.endsWith(".original") && !n.contains("-sources") && !n.contains("-javadoc");
                    })
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString().contains(jarName) ? 0 : 1)
                            .thenComparing(p -> p.getFileName().toString().length()))
                    .toList();
            if (jars.size() == 1) return jars.get(0);
            if (!jars.isEmpty()) {
                // Prefer jar matching jarName or directory name; otherwise first plausible.
                for (Path p : jars) {
                    String n = p.getFileName().toString();
                    if (n.equals(jarName + ".jar") || n.startsWith(jarName)) return p;
                }
                return jars.get(0);
            }
        } catch (IOException ignored) {
        }
        return expected;
    }
}
