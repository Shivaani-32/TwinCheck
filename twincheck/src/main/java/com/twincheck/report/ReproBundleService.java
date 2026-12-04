package com.twincheck.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.twincheck.Redactor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Creates a redacted reproducibility bundle from a report directory. */
@Component
public final class ReproBundleService {
    private static final Set<String> TEXT_EXT = Set.of(
            ".log", ".json", ".html", ".htm", ".txt", ".md", ".yaml", ".yml", ".xml", ".csv", ".properties", ".conf");

    private final ObjectMapper mapper;
    private final Redactor redactor;

    public ReproBundleService(ObjectMapper mapper, Redactor redactor) {
        this.mapper = mapper;
        this.redactor = redactor;
    }

    public Path bundle(Path runDir, Path outZip, Path configPath, List<Path> scenarioPaths) throws IOException {
        Path dir = runDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new IllegalArgumentException("Run directory does not exist: " + dir);
        }
        Path reportJson = dir.resolve("report.json");
        if (!Files.exists(reportJson)) {
            throw new IllegalArgumentException("report.json not found in run directory: " + dir);
        }

        JsonNode report = mapper.readTree(Files.readString(reportJson, StandardCharsets.UTF_8));
        String runId = text(report, "runId", dir.getFileName().toString());

        Path zip = outZip != null ? outZip.toAbsolutePath().normalize()
                : dir.resolve(runId + "-repro-bundle.zip");
        Files.createDirectories(zip.getParent());

        List<ManifestFile> manifestFiles = new ArrayList<>();
        try (OutputStream fos = Files.newOutputStream(zip);
             ZipOutputStream zos = new ZipOutputStream(fos)) {

            // Core report files
            copyFileToZip(dir, reportJson, "report.json", zos, manifestFiles, true);
            Path reportHtml = dir.resolve("report.html");
            if (Files.exists(reportHtml)) {
                copyFileToZip(dir, reportHtml, "report.html", zos, manifestFiles, true);
            }
            Path junit = dir.resolve("junit.xml");
            if (Files.exists(junit)) {
                copyFileToZip(dir, junit, "junit.xml", zos, manifestFiles, true);
            }
            Path sarif = dir.resolve("report.sarif");
            if (Files.exists(sarif)) {
                copyFileToZip(dir, sarif, "report.sarif", zos, manifestFiles, true);
            }

            // Logs (all files under logs/)
            Path logsDir = dir.resolve("logs");
            if (Files.isDirectory(logsDir)) {
                Files.walkFileTree(logsDir, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        String rel = dir.relativize(file).toString().replace('\\', '/');
                        copyFileToZip(dir, file, rel, zos, manifestFiles, true);
                        return FileVisitResult.CONTINUE;
                    }
                });
            }

            // Optional config
            if (configPath != null && Files.exists(configPath)) {
                Path cfg = configPath.toAbsolutePath().normalize();
                String name = "inputs/config/" + cfg.getFileName();
                copyFileToZip(cfg.getParent(), cfg, name, zos, manifestFiles, true);
            }

            // Optional scenarios
            if (scenarioPaths != null) {
                for (Path sp : scenarioPaths) {
                    if (sp == null || !Files.exists(sp)) continue;
                    Path p = sp.toAbsolutePath().normalize();
                    if (Files.isDirectory(p)) {
                        Files.walkFileTree(p, new SimpleFileVisitor<>() {
                            @Override
                            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                                String relUnder = p.getFileName() + "/" + p.relativize(file).toString().replace('\\', '/');
                                copyFileToZip(p.getParent(), file, "inputs/scenarios/" + relUnder, zos, manifestFiles, true);
                                return FileVisitResult.CONTINUE;
                            }
                        });
                    } else {
                        copyFileToZip(p.getParent(), p, "inputs/scenarios/" + p.getFileName(), zos, manifestFiles, true);
                    }
                }
            }

            // Generated metadata
            String resolvedConfig = buildResolvedConfigJson(report);
            writeTextEntry(zos, "resolved-config.json", resolvedConfig, manifestFiles);

            String reproduce = buildReproduceMd(report, configPath, scenarioPaths);
            writeTextEntry(zos, "reproduce.md", reproduce, manifestFiles);

            String manifest = buildManifest(runId, dir, manifestFiles, report);
            // manifest itself not in its own file list checksum before writing; write last
            zos.putNextEntry(new ZipEntry("bundle-manifest.json"));
            byte[] manifestBytes = manifest.getBytes(StandardCharsets.UTF_8);
            zos.write(manifestBytes);
            zos.closeEntry();
        }

        return zip;
    }

    private void copyFileToZip(Path base, Path file, String entryName, ZipOutputStream zos,
                               List<ManifestFile> manifestFiles, boolean redactText) throws IOException {
        if (file == null || !Files.exists(file) || Files.isDirectory(file)) return;
        byte[] bytes = Files.readAllBytes(file);
        if (redactText && isTextFile(file)) {
            String text = new String(bytes, StandardCharsets.UTF_8);
            text = redactor.redact(text);
            bytes = text.getBytes(StandardCharsets.UTF_8);
        }
        zos.putNextEntry(new ZipEntry(entryName));
        zos.write(bytes);
        zos.closeEntry();
        manifestFiles.add(new ManifestFile(entryName, bytes.length, sha256(bytes)));
    }

    private void writeTextEntry(ZipOutputStream zos, String entryName, String content,
                                List<ManifestFile> manifestFiles) throws IOException {
        String redacted = redactor.redact(content == null ? "" : content);
        byte[] bytes = redacted.getBytes(StandardCharsets.UTF_8);
        zos.putNextEntry(new ZipEntry(entryName));
        zos.write(bytes);
        zos.closeEntry();
        manifestFiles.add(new ManifestFile(entryName, bytes.length, sha256(bytes)));
    }

    private boolean isTextFile(Path file) {
        String name = file.getFileName().toString().toLowerCase();
        for (String ext : TEXT_EXT) if (name.endsWith(ext)) return true;
        return false;
    }

    private String buildResolvedConfigJson(JsonNode report) throws IOException {
        ObjectNode out = mapper.createObjectNode();
        out.put("runId", text(report, "runId", null));
        out.put("startedAt", text(report, "startedAt", null));
        out.put("finishedAt", text(report, "finishedAt", null));
        out.put("postgresImage", text(report, "postgresImage", null));
        out.set("databaseScripts", report.path("databaseScripts"));
        out.set("normalizationRules", report.path("normalizationRules"));
        out.set("databaseNormalizationRules", report.path("databaseNormalizationRules"));
        out.set("summary", report.path("summary"));
        out.set("oldVersion", report.path("oldVersion"));
        out.set("newVersion", report.path("newVersion"));
        out.put("migrationAware", report.path("migrationAware").asBoolean(false));
        out.put("hasImpactEvidencePack", !report.path("impactEvidencePack").isMissingNode() && !report.path("impactEvidencePack").isNull());
        out.put("hasStateCompatibility", !report.path("stateCompatibility").isMissingNode() && !report.path("stateCompatibility").isNull());
        out.put("hasOperationalResilience", !report.path("operationalResilience").isMissingNode() && !report.path("operationalResilience").isNull());
        out.set("limitations", report.path("limitations"));
        out.put("note", "Best-effort resolved config snapshot extracted from report.json. Original CLI args/config file may contain additional options.");
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(out);
    }

    private String buildReproduceMd(JsonNode report, Path configPath, List<Path> scenarioPaths) {
        StringBuilder md = new StringBuilder();
        md.append("# Reproduce TwinCheck run\n\n");
        md.append("This bundle was generated for run `").append(text(report, "runId", "unknown")).append("`.\n\n");
        md.append("## Contents\n");
        md.append("- `report.json` / `report.html`: redacted report evidence\n");
        md.append("- `logs/`: redacted logs\n");
        md.append("- `resolved-config.json`: best-effort config snapshot extracted from report\n");
        md.append("- `bundle-manifest.json`: file checksums and metadata\n");
        if (configPath != null) md.append("- `inputs/config/...`: config file provided at bundle time\n");
        if (scenarioPaths != null && !scenarioPaths.isEmpty()) md.append("- `inputs/scenarios/...`: scenario files provided at bundle time\n");
        md.append("\n## Best-effort reproduce command\n\n");
        md.append("Review and adjust paths for your machine. This command is inferred from report metadata and may be incomplete.\n\n");
        md.append("```bash\n");
        md.append("java -jar twincheck/target/twincheck.jar run \\\n");
        String oldSrc = text(report.path("oldVersion"), "sourcePath", "<old-app-dir>");
        String newSrc = text(report.path("newVersion"), "sourcePath", "<new-app-dir>");
        String oldJava = text(report.path("oldVersion"), "javaExecutable", "<old-java>");
        String newJava = text(report.path("newVersion"), "javaExecutable", "<new-java>");
        md.append("  --old ").append(shellQuote(oldSrc)).append(" \\\n");
        md.append("  --new ").append(shellQuote(newSrc)).append(" \\\n");
        md.append("  --scenarios <scenarios-path> \\\n");
        md.append("  --old-java ").append(shellQuote(oldJava)).append(" \\\n");
        md.append("  --new-java ").append(shellQuote(newJava));
        if (configPath != null) md.append(" \\\n  --config ").append(shellQuote(configPath.toString()));
        if (report.path("migrationAware").asBoolean(false)) md.append(" \\\n  --migration-aware");
        if (!report.path("impactEvidencePack").isMissingNode() && !report.path("impactEvidencePack").isNull()) md.append(" \\\n  --impact-analysis");
        if (!report.path("stateCompatibility").isMissingNode() && !report.path("stateCompatibility").isNull() && report.path("stateCompatibility").path("enabled").asBoolean(false)) md.append(" \\\n  --redis-enabled --state-compatibility-scenarios <state-compat-scenarios>");
        if (!report.path("operationalResilience").isMissingNode() && !report.path("operationalResilience").isNull() && report.path("operationalResilience").path("enabled").asBoolean(false)) md.append(" \\\n  --operational-resilience");
        md.append("\n```\n\n");
        md.append("## Safety notes\n");
        md.append("- Logs and report fields are redacted by TwinCheck redaction rules before bundling, but review before sharing externally.\n");
        md.append("- This bundle does not include application source code, jars, or Docker images.\n");
        return md.toString();
    }

    private String buildManifest(String runId, Path dir, List<ManifestFile> files, JsonNode report) throws IOException {
        ObjectNode root = mapper.createObjectNode();
        root.put("bundleType", "twincheck-repro-bundle");
        root.put("version", "1");
        root.put("createdAt", Instant.now().toString());
        root.put("runId", runId);
        root.put("sourceReportDir", dir.toString());
        root.set("summary", report.path("summary"));
        ObjectNode env = root.putObject("environment");
        env.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch"));
        env.put("javaVersion", System.getProperty("java.version"));
        env.put("user", System.getProperty("user.name", "unknown"));
        ArrayNode arr = root.putArray("files");
        for (ManifestFile f : files) {
            ObjectNode n = arr.addObject();
            n.put("path", f.path);
            n.put("sizeBytes", f.sizeBytes);
            n.put("sha256", f.sha256);
        }
        root.putArray("notes")
                .add("All bundled text files were passed through TwinCheck redaction rules.")
                .add("Review bundle contents before sharing; redaction is best-effort.")
                .add("Bundle does not include source code, build artifacts, or Docker images.");
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root);
    }

    private static String text(JsonNode node, String field, String def) {
        if (node == null) return def;
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) return def;
        String s = v.asText();
        return s == null || s.isBlank() ? def : s;
    }

    private static String shellQuote(String s) {
        if (s == null) return "''";
        if (s.matches("[A-Za-z0-9_./:=+-]+")) return s;
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : dig) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private record ManifestFile(String path, long sizeBytes, String sha256) {}
}
