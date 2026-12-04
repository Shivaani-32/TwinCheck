package com.twincheck.impact;

import com.twincheck.config.RunnerConfig;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
public final class ChangeInventoryBuilder {

    public ChangeInventory build(Path oldDir, Path newDir, RunnerConfig config) {
        ChangeInventory inv = new ChangeInventory();
        inv.setOldSource(oldDir == null ? null : oldDir.toAbsolutePath().normalize().toString());
        inv.setNewSource(newDir == null ? null : newDir.toAbsolutePath().normalize().toString());

        if (oldDir == null || newDir == null || !Files.isDirectory(oldDir) || !Files.isDirectory(newDir)) {
            inv.setSummary(ChangeInventory.Summary.from(inv));
            return inv;
        }

        comparePoms(oldDir.resolve("pom.xml"), newDir.resolve("pom.xml"), inv);
        compareConfigFiles(oldDir, newDir, inv);
        compareSourceCode(oldDir, newDir, inv);
        compareMigrationScripts(oldDir, newDir, config, inv);
        inv.setSummary(ChangeInventory.Summary.from(inv));
        return inv;
    }

    private void comparePoms(Path oldPom, Path newPom, ChangeInventory inv) {
        PomInfo oldInfo = parsePom(oldPom);
        PomInfo newInfo = parsePom(newPom);
        String pomPath = "pom.xml";

        addRuntimeIfChanged(inv, "RUNTIME-JAVA", "JAVA_VERSION", pomPath,
                "Java version", oldInfo.javaVersion, newInfo.javaVersion);
        addRuntimeIfChanged(inv, "RUNTIME-SPRING-BOOT", "SPRING_BOOT_VERSION", pomPath,
                "Spring Boot parent/version", oldInfo.springBootVersion, newInfo.springBootVersion);
        addRuntimeIfChanged(inv, "RUNTIME-SPRING-BOOT-PARENT", "SPRING_BOOT_PARENT", pomPath,
                "Maven parent", oldInfo.parent, newInfo.parent);

        Map<String, String> oldDeps = oldInfo.dependencies;
        Map<String, String> newDeps = newInfo.dependencies;
        Set<String> keys = new TreeSet<>();
        keys.addAll(oldDeps.keySet());
        keys.addAll(newDeps.keySet());
        int depIdx = 1;
        for (String key : keys) {
            String ov = oldDeps.get(key);
            String nv = newDeps.get(key);
            if (Objects.equals(ov, nv)) continue;
            String type = ov == null ? "ADDED" : nv == null ? "REMOVED" : "MODIFIED";
            String detail = type + " dependency " + key + " (" + display(ov) + " -> " + display(nv) + ")";
            inv.getDependencyChanges().add(new ChangeItem("DEP-" + depIdx++, "DEPENDENCY", type, pomPath, detail, ov, nv));
        }

        // other notable properties
        Map<String, String> oldProps = oldInfo.properties;
        Map<String, String> newProps = newInfo.properties;
        Set<String> propKeys = new TreeSet<>();
        propKeys.addAll(oldProps.keySet());
        propKeys.addAll(newProps.keySet());
        int propIdx = 1;
        for (String key : propKeys) {
            if ("java.version".equals(key) || "maven.compiler.source".equals(key) || "maven.compiler.target".equals(key)) {
                continue; // represented as runtime
            }
            String ov = oldProps.get(key);
            String nv = newProps.get(key);
            if (Objects.equals(ov, nv)) continue;
            String type = ov == null ? "ADDED" : nv == null ? "REMOVED" : "MODIFIED";
            inv.getRuntimeChanges().add(new ChangeItem("RUNTIME-PROP-" + propIdx++, "BUILD_PROPERTY", type, pomPath,
                    type + " Maven property " + key + " (" + display(ov) + " -> " + display(nv) + ")", ov, nv));
        }
    }

    private void addRuntimeIfChanged(ChangeInventory inv, String id, String kind, String path,
                                     String label, String oldValue, String newValue) {
        if (Objects.equals(normalize(oldValue), normalize(newValue))) return;
        String type = isBlank(oldValue) ? "ADDED" : isBlank(newValue) ? "REMOVED" : "MODIFIED";
        inv.getRuntimeChanges().add(new ChangeItem(id, kind, type, path,
                type + " " + label + ": " + display(oldValue) + " -> " + display(newValue),
                oldValue, newValue));
    }

    private void compareConfigFiles(Path oldDir, Path newDir, ChangeInventory inv) {
        Set<String> relPaths = new TreeSet<>();
        relPaths.addAll(findFiles(oldDir, "src/main/resources", this::isConfigFile));
        relPaths.addAll(findFiles(newDir, "src/main/resources", this::isConfigFile));
        // also common top-level config
        for (String p : List.of("application.properties", "application.yml", "application.yaml")) {
            if (Files.exists(oldDir.resolve(p)) || Files.exists(newDir.resolve(p))) relPaths.add(p);
        }
        int idx = 1;
        for (String rel : relPaths) {
            Path o = oldDir.resolve(rel);
            Path n = newDir.resolve(rel);
            boolean oe = Files.isRegularFile(o);
            boolean ne = Files.isRegularFile(n);
            if (!oe && !ne) continue;
            String type = !oe ? "ADDED" : !ne ? "REMOVED" : sameContent(o, n) ? null : "MODIFIED";
            if (type == null) continue;
            String detail = type + " config file " + rel;
            String oldVal = oe ? safeRead(o) : null;
            String newVal = ne ? safeRead(n) : null;
            if ("MODIFIED".equals(type)) {
                detail += "; " + summarizeDiff(oldVal, newVal);
            }
            inv.getConfigChanges().add(new ChangeItem("CFG-" + idx++, "CONFIG_FILE", type, rel, detail,
                    abbreviate(oldVal, 4000), abbreviate(newVal, 4000)));
        }
    }

    private boolean isConfigFile(Path root, Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.startsWith("application") && (name.endsWith(".properties") || name.endsWith(".yml") || name.endsWith(".yaml"))
                || name.endsWith(".xml") && name.contains("log")
                || name.equals("bootstrap.properties") || name.equals("bootstrap.yml") || name.equals("bootstrap.yaml");
    }

    private void compareSourceCode(Path oldDir, Path newDir, ChangeInventory inv) {
        Set<String> relPaths = new TreeSet<>();
        relPaths.addAll(findFiles(oldDir, "src/main/java", (root, p) -> p.toString().endsWith(".java")));
        relPaths.addAll(findFiles(newDir, "src/main/java", (root, p) -> p.toString().endsWith(".java")));
        int idx = 1;
        for (String rel : relPaths) {
            Path o = oldDir.resolve(rel);
            Path n = newDir.resolve(rel);
            boolean oe = Files.isRegularFile(o);
            boolean ne = Files.isRegularFile(n);
            if (!oe && !ne) continue;
            String type = !oe ? "ADDED" : !ne ? "REMOVED" : sameContent(o, n) ? null : "MODIFIED";
            if (type == null) continue;
            String oldVal = oe ? safeRead(o) : null;
            String newVal = ne ? safeRead(n) : null;
            String detail = type + " source file " + rel;
            if ("MODIFIED".equals(type)) {
                detail += "; " + summarizeDiff(oldVal, newVal);
            }
            inv.getSourceCodeChanges().add(new ChangeItem("SRC-" + idx++, "SOURCE_FILE", type, rel, detail,
                    abbreviate(oldVal, 6000), abbreviate(newVal, 6000)));
        }
    }

    private void compareMigrationScripts(Path oldDir, Path newDir, RunnerConfig config, ChangeInventory inv) {
        Map<String, String> oldScripts = new LinkedHashMap<>();
        Map<String, String> newScripts = new LinkedHashMap<>();
        // scripts inside app dirs
        collectSqlFiles(oldDir, "src/main/resources/db/migration", oldScripts, "app:");
        collectSqlFiles(newDir, "src/main/resources/db/migration", newScripts, "app:");
        collectSqlFiles(oldDir, "db/migration", oldScripts, "app:");
        collectSqlFiles(newDir, "db/migration", newScripts, "app:");

        // configured scripts (resolved relative to cwd, oldDir, newDir)
        for (String s : safeList(config.getOldDatabaseScripts())) collectConfiguredScript(s, oldDir, newDir, oldScripts, "config:old-db:");
        for (String s : safeList(config.getDatabaseScripts())) {
            collectConfiguredScript(s, oldDir, newDir, oldScripts, "config:db:");
            collectConfiguredScript(s, oldDir, newDir, newScripts, "config:db:");
        }
        for (String s : safeList(config.getMigrationScripts())) collectConfiguredScript(s, oldDir, newDir, newScripts, "config:migration:");
        if (!isBlank(config.getMigrationScriptsDirectory())) {
            collectConfiguredScript(config.getMigrationScriptsDirectory(), oldDir, newDir, newScripts, "config:migration-dir:");
        }

        Set<String> keys = new TreeSet<>();
        keys.addAll(oldScripts.keySet());
        keys.addAll(newScripts.keySet());
        int idx = 1;
        for (String key : keys) {
            String ov = oldScripts.get(key);
            String nv = newScripts.get(key);
            if (Objects.equals(ov, nv)) continue;
            String type = ov == null ? "ADDED" : nv == null ? "REMOVED" : "MODIFIED";
            String detail = type + " migration/db script " + key;
            if ("MODIFIED".equals(type)) detail += "; " + summarizeDiff(ov, nv);
            inv.getMigrationScriptChanges().add(new ChangeItem("MIG-" + idx++, "MIGRATION_SCRIPT", type, key,
                    detail, abbreviate(ov, 4000), abbreviate(nv, 4000)));
        }
    }

    private void collectSqlFiles(Path base, String relDir, Map<String, String> out, String prefix) {
        Path dir = base.resolve(relDir);
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".sql"))
                    .sorted()
                    .forEach(p -> {
                        String key = prefix + base.relativize(p).toString().replace('\\', '/');
                        out.put(key, safeRead(p));
                    });
        } catch (IOException ignored) { }
    }

    private void collectConfiguredScript(String raw, Path oldDir, Path newDir, Map<String, String> out, String prefix) {
        if (isBlank(raw)) return;
        Path p = Path.of(raw);
        List<Path> candidates = new ArrayList<>();
        if (p.isAbsolute()) candidates.add(p);
        else {
            candidates.add(Path.of(raw));
            candidates.add(oldDir.resolve(raw));
            candidates.add(newDir.resolve(raw));
            candidates.add(oldDir.resolve(raw).normalize());
            candidates.add(newDir.resolve(raw).normalize());
        }
        for (Path c : candidates) {
            Path abs = c.toAbsolutePath().normalize();
            if (Files.isRegularFile(abs)) {
                String key = prefix + logicalName(abs, oldDir, newDir, raw);
                out.putIfAbsent(key, safeRead(abs));
                return;
            }
            if (Files.isDirectory(abs)) {
                try (Stream<Path> walk = Files.walk(abs)) {
                    List<Path> files = walk.filter(Files::isRegularFile)
                            .filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".sql"))
                            .sorted().toList();
                    for (Path f : files) {
                        String key = prefix + logicalName(f, oldDir, newDir, raw);
                        out.putIfAbsent(key, safeRead(f));
                    }
                } catch (IOException ignored) { }
                return;
            }
        }
        // missing script - record as evidence of absence? skip here; migration executor reports failures.
    }

    private String logicalName(Path abs, Path oldDir, Path newDir, String raw) {
        Path n = abs.toAbsolutePath().normalize();
        for (Path base : List.of(oldDir.toAbsolutePath().normalize(), newDir.toAbsolutePath().normalize())) {
            if (n.startsWith(base)) return base.relativize(n).toString().replace('\\', '/');
        }
        return raw.replace('\\', '/');
    }

    private Set<String> findFiles(Path base, String relDir, java.util.function.BiPredicate<Path, Path> filter) {
        Path dir = base.resolve(relDir);
        if (!Files.isDirectory(dir)) return Set.of();
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> filter.test(base, p))
                    .map(p -> base.relativize(p).toString().replace('\\', '/'))
                    .collect(Collectors.toCollection(TreeSet::new));
        } catch (IOException e) {
            return Set.of();
        }
    }

    private boolean sameContent(Path a, Path b) {
        try {
            return Files.mismatch(a, b) == -1L;
        } catch (IOException e) {
            return Objects.equals(safeRead(a), safeRead(b));
        }
    }

    private String safeRead(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "<unreadable: " + e.getMessage() + ">";
        }
    }

    private String summarizeDiff(String oldVal, String newVal) {
        List<String> oldLines = oldVal == null ? List.of() : oldVal.lines().toList();
        List<String> newLines = newVal == null ? List.of() : newVal.lines().toList();
        if (oldLines.equals(newLines)) return "no textual change";
        List<String> changes = new ArrayList<>();
        int max = Math.max(oldLines.size(), newLines.size());
        int added = 0, removed = 0, modified = 0;
        for (int i = 0; i < max; i++) {
            String o = i < oldLines.size() ? oldLines.get(i) : null;
            String n = i < newLines.size() ? newLines.get(i) : null;
            if (Objects.equals(o, n)) continue;
            if (o == null) { added++; if (changes.size() < 8) changes.add("+ " + trim(n)); }
            else if (n == null) { removed++; if (changes.size() < 8) changes.add("- " + trim(o)); }
            else { modified++; if (changes.size() < 8) changes.add("~ " + trim(o) + " => " + trim(n)); }
        }
        // If many changes, also try to give a more meaningful summary by finding unique lines
        if (changes.size() >= 8 && (added + removed + modified) > 8) {
            Set<String> os = new LinkedHashSet<>(oldLines);
            Set<String> ns = new LinkedHashSet<>(newLines);
            List<String> onlyOld = os.stream().filter(s -> !ns.contains(s)).limit(5).map(s -> "- " + trim(s)).toList();
            List<String> onlyNew = ns.stream().filter(s -> !os.contains(s)).limit(5).map(s -> "+ " + trim(s)).toList();
            changes = new ArrayList<>();
            changes.addAll(onlyOld);
            changes.addAll(onlyNew);
        }
        String stats = "lines: old=" + oldLines.size() + " new=" + newLines.size()
                + " changed~" + modified + " +"+ added + " -"+ removed;
        if (changes.isEmpty()) return stats;
        return stats + "; " + String.join(" | ", changes);
    }

    private String trim(String s) {
        if (s == null) return "<null>";
        String t = s.strip();
        return t.length() <= 160 ? t : t.substring(0, 160) + "...";
    }

    private String abbreviate(String s, int max) {
        if (s == null) return null;
        if (s.length() <= max) return s;
        return s.substring(0, max) + "\n...<truncated>";
    }

    private static String display(String v) { return v == null || v.isBlank() ? "<absent>" : v; }
    private static String normalize(String v) { return v == null ? null : v.trim(); }
    private static boolean isBlank(String v) { return v == null || v.isBlank(); }
    private static <T> List<T> safeList(List<T> l) { return l == null ? List.of() : l; }

    private PomInfo parsePom(Path pom) {
        PomInfo info = new PomInfo();
        if (!Files.isRegularFile(pom)) return info;
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);
            Document doc = dbf.newDocumentBuilder().parse(pom.toFile());
            doc.getDocumentElement().normalize();
            Element root = doc.getDocumentElement();

            Element parent = firstChild(root, "parent");
            if (parent != null) {
                String g = text(parent, "groupId");
                String a = text(parent, "artifactId");
                String v = text(parent, "version");
                info.parent = g + ":" + a + ":" + v;
                if ("org.springframework.boot".equals(g) && "spring-boot-starter-parent".equals(a)) {
                    info.springBootVersion = v;
                }
            }

            Element props = firstChild(root, "properties");
            if (props != null) {
                NodeList children = props.getChildNodes();
                for (int i = 0; i < children.getLength(); i++) {
                    Node n = children.item(i);
                    if (n instanceof Element e) {
                        info.properties.put(e.getTagName(), e.getTextContent().trim());
                    }
                }
            }
            info.javaVersion = firstNonBlank(info.properties.get("java.version"),
                    info.properties.get("maven.compiler.release"),
                    info.properties.get("maven.compiler.target"),
                    info.properties.get("maven.compiler.source"));

            Element deps = firstChild(root, "dependencies");
            if (deps != null) {
                NodeList depNodes = deps.getChildNodes();
                for (int i = 0; i < depNodes.getLength(); i++) {
                    Node n = depNodes.item(i);
                    if (!(n instanceof Element e) || !"dependency".equals(e.getTagName())) continue;
                    String g = text(e, "groupId");
                    String a = text(e, "artifactId");
                    String v = resolve(text(e, "version"), info.properties);
                    String scope = text(e, "scope");
                    String key = g + ":" + a;
                    String val = v == null ? "<managed>" : v;
                    if (!isBlank(scope)) val = val + " [" + scope + "]";
                    info.dependencies.put(key, val);
                }
            }

            Element dm = firstChild(root, "dependencyManagement");
            if (dm != null) {
                Element dmDeps = firstChild(dm, "dependencies");
                if (dmDeps != null) {
                    NodeList depNodes = dmDeps.getChildNodes();
                    for (int i = 0; i < depNodes.getLength(); i++) {
                        Node n = depNodes.item(i);
                        if (!(n instanceof Element e) || !"dependency".equals(e.getTagName())) continue;
                        String g = text(e, "groupId");
                        String a = text(e, "artifactId");
                        String v = resolve(text(e, "version"), info.properties);
                        String key = g + ":" + a + " (dependencyManagement)";
                        info.dependencies.put(key, v == null ? "<managed>" : v);
                    }
                }
            }
        } catch (Exception ignored) {
            // leave info partial; inventory should be best-effort but deterministic
        }
        return info;
    }

    private String resolve(String value, Map<String, String> props) {
        if (value == null) return null;
        String v = value.trim();
        if (v.startsWith("${") && v.endsWith("}")) {
            String key = v.substring(2, v.length() - 1);
            return props.getOrDefault(key, v);
        }
        return v;
    }

    private Element firstChild(Element parent, String name) {
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node n = nodes.item(i);
            if (n instanceof Element e && name.equals(e.getTagName())) return e;
        }
        return null;
    }

    private String text(Element parent, String name) {
        Element e = firstChild(parent, name);
        return e == null ? null : e.getTextContent().trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static final class PomInfo {
        String parent;
        String springBootVersion;
        String javaVersion;
        Map<String, String> properties = new TreeMap<>();
        Map<String, String> dependencies = new TreeMap<>();
    }
}
