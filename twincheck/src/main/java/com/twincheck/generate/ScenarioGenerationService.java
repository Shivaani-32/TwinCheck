package com.twincheck.generate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Generates draft TwinCheck scenarios from OpenAPI specs (MVP, human review required). */
@Component
public final class ScenarioGenerationService {
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory()
            .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
            .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES));
    private final ObjectMapper jsonMapper = new ObjectMapper();
    private final ObjectMapper yamlReader = new ObjectMapper(new YAMLFactory());

    public List<Path> generateFromOpenApi(Path openApiSpec, Path outDir) throws IOException {
        if (openApiSpec == null || !Files.exists(openApiSpec)) throw new IOException("OpenAPI spec not found: " + openApiSpec);
        Files.createDirectories(outDir);
        JsonNode root = readSpec(openApiSpec);
        JsonNode paths = root.path("paths");
        if (!paths.isObject()) return List.of();

        List<Path> written = new ArrayList<>();
        List<String> pathNames = new ArrayList<>();
        paths.fieldNames().forEachRemaining(pathNames::add);
        Collections.sort(pathNames);

        for (String p : pathNames) {
            JsonNode item = paths.path(p);
            for (String method : List.of("get", "post", "put", "patch", "delete")) {
                if (!item.has(method)) continue;
                JsonNode op = item.path(method);
                ObjectNode scenario = buildScenario(p, method, op, root);
                String safeName = safeName(method + "-" + p);
                Path out = outDir.resolve(safeName + ".yaml");
                yamlMapper.writerWithDefaultPrettyPrinter().writeValue(out.toFile(), scenario);
                written.add(out);
            }
        }

        // Write a README for reviewers
        String readme = "# Generated scenarios (DRAFT)\n\n"
                + "These scenarios were auto-suggested by TwinCheck from OpenAPI: `" + openApiSpec.getFileName() + "`.\n\n"
                + "## Required review before use\n"
                + "- Fill in TODO placeholders for path params, headers, auth, and request bodies.\n"
                + "- Verify expected status codes and captured variables.\n"
                + "- Add assertions/steps for realistic workflows; single-endpoint drafts may be incomplete.\n"
                + "- Do not treat generated scenarios as authoritative coverage.\n";
        Files.writeString(outDir.resolve("README.generated.md"), readme);
        return written;
    }

    private ObjectNode buildScenario(String path, String method, JsonNode op, JsonNode root) {
        ObjectNode scenario = yamlMapper.createObjectNode();
        String opId = op.path("operationId").asText("");
        String summary = op.path("summary").asText(opId.isBlank() ? method.toUpperCase() + " " + path : opId);
        scenario.put("name", "generated-" + safeName(method + "-" + path));
        scenario.put("description", "[DRAFT][GENERATED] " + summary + " — Review and complete TODO placeholders before running.");
        scenario.put("type", "generated-draft");

        ArrayNode steps = scenario.putArray("steps");
        ObjectNode step = steps.addObject();
        step.put("name", safeName(method + "-" + path));
        ObjectNode request = step.putObject("request");
        request.put("method", method.toUpperCase());
        request.put("path", parameterizedPath(path, op));

        // Headers
        ObjectNode headers = request.putObject("headers");
        boolean needsAuth = op.has("security") || root.has("security");
        if (needsAuth) headers.put("Authorization", "Bearer {{TODO_AUTH_TOKEN}}");
        headers.put("Accept", "application/json");

        // Body for write methods
        if (List.of("post", "put", "patch").contains(method)) {
            JsonNode schema = requestSchema(op);
            request.set("body", exampleFromSchema(schema, root, 0));
            headers.put("Content-Type", "application/json");
        }

        // Basic captures for common id fields
        ObjectNode captures = step.putObject("captures");
        if (List.of("post").contains(method)) captures.put("id", "$.id");
        if (captures.isEmpty()) step.remove("captures");
        if (headers.isEmpty()) request.remove("headers");
        return scenario;
    }

    private String parameterizedPath(String path, JsonNode op) {
        String p = path;
        // Replace {param} with {{TODO_param}}
        p = p.replaceAll("\\{([^}]+)\\}", "{{TODO_$1}}");
        // Add simple query params with TODO
        List<String> queryParams = new ArrayList<>();
        JsonNode params = op.path("parameters");
        if (params.isArray()) {
            for (JsonNode param : params) {
                if ("query".equalsIgnoreCase(param.path("in").asText())) {
                    String name = param.path("name").asText("param");
                    queryParams.add(name + "={{TODO_" + name + "}}");
                }
            }
        }
        if (!queryParams.isEmpty()) p += "?" + String.join("&", queryParams);
        return p;
    }

    private JsonNode requestSchema(JsonNode op) {
        JsonNode content = op.path("requestBody").path("content");
        if (content.has("application/json")) return content.path("application/json").path("schema");
        Iterator<String> fields = content.fieldNames();
        if (fields.hasNext()) return content.path(fields.next()).path("schema");
        return yamlMapper.missingNode();
    }

    private JsonNode exampleFromSchema(JsonNode schema, JsonNode root, int depth) {
        if (depth > 4 || schema == null || schema.isMissingNode() || schema.isNull()) {
            return yamlMapper.createObjectNode().put("TODO", "provide request body");
        }
        if (schema.has("$ref")) {
            String ref = schema.path("$ref").asText();
            JsonNode resolved = resolveRef(root, ref);
            if (resolved != null && !resolved.isMissingNode()) return exampleFromSchema(resolved, root, depth + 1);
            return yamlMapper.createObjectNode().put("TODO", "resolve " + ref);
        }
        if (schema.has("example")) return schema.get("example").deepCopy();
        String type = schema.path("type").asText("");
        if ("object".equals(type) || schema.has("properties")) {
            ObjectNode obj = yamlMapper.createObjectNode();
            JsonNode props = schema.path("properties");
            Iterator<String> names = props.fieldNames();
            int count = 0;
            while (names.hasNext() && count < 20) {
                String name = names.next();
                obj.set(name, exampleFromSchema(props.path(name), root, depth + 1));
                count++;
            }
            if (obj.isEmpty()) obj.put("TODO", "complete object body");
            return obj;
        }
        if ("array".equals(type)) {
            ArrayNode arr = yamlMapper.createArrayNode();
            arr.add(exampleFromSchema(schema.path("items"), root, depth + 1));
            return arr;
        }
        if ("string".equals(type)) return yamlMapper.getNodeFactory().textNode("TODO_STRING");
        if ("integer".equals(type)) return yamlMapper.getNodeFactory().numberNode(0);
        if ("number".equals(type)) return yamlMapper.getNodeFactory().numberNode(0.0);
        if ("boolean".equals(type)) return yamlMapper.getNodeFactory().booleanNode(false);
        return yamlMapper.createObjectNode().put("TODO", "complete value");
    }

    private JsonNode resolveRef(JsonNode root, String ref) {
        if (ref == null || !ref.startsWith("#/")) return null;
        String[] parts = ref.substring(2).split("/");
        JsonNode cur = root;
        for (String part : parts) {
            cur = cur.path(part.replace("~1", "/").replace("~0", "~"));
            if (cur.isMissingNode()) return null;
        }
        return cur;
    }

    private String safeName(String s) {
        return s.toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "")
                .replaceAll("-{2,}", "-");
    }

    private JsonNode readSpec(Path p) throws IOException {
        String name = p.getFileName().toString().toLowerCase();
        String content = Files.readString(p);
        if (name.endsWith(".yaml") || name.endsWith(".yml")) return yamlReader.readTree(content);
        return jsonMapper.readTree(content);
    }

    /** Best-effort Spring controller scan. Generates drafts; review required. */
    public List<Path> generateFromSpringApp(Path appDir, Path outDir) throws IOException {
        if (appDir == null || !Files.exists(appDir)) throw new IOException("App directory not found: " + appDir);
        Path src = appDir.resolve("src/main/java");
        if (!Files.exists(src)) src = appDir;
        Files.createDirectories(outDir);
        List<Path> written = new ArrayList<>();
        if (!Files.exists(src)) return written;
        try (var walk = Files.walk(src)) {
            for (Path java : (Iterable<Path>) walk.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String content = Files.readString(java);
                if (!content.contains("@RestController") && !content.contains("@Controller")) continue;
                String basePath = extractBasePath(content);
                for (String[] mapping : extractMappings(content)) {
                    String method = mapping[0];
                    String p = normalizePath(basePath, mapping[1]);
                    ObjectNode scenario = yamlMapper.createObjectNode();
                    scenario.put("name", "generated-" + safeName(method + "-" + p));
                    scenario.put("description", "[DRAFT][GENERATED] Best-effort scan from " + appDir.relativize(java) + ". Review TODOs before use.");
                    scenario.put("type", "generated-draft");
                    ArrayNode steps = scenario.putArray("steps");
                    ObjectNode step = steps.addObject();
                    step.put("name", safeName(method + "-" + p));
                    ObjectNode request = step.putObject("request");
                    request.put("method", method.toUpperCase());
                    request.put("path", p.replaceAll("\\{([^}]+)\\}", "{{TODO_$1}}"));
                    ObjectNode headers = request.putObject("headers");
                    headers.put("Accept", "application/json");
                    if (List.of("POST", "PUT", "PATCH").contains(method.toUpperCase())) {
                        headers.put("Content-Type", "application/json");
                        ObjectNode body = request.putObject("body");
                        body.put("TODO", "complete request body from DTO");
                    }
                    Path out = outDir.resolve(safeName(method + "-" + p) + ".yaml");
                    if (!Files.exists(out)) {
                        yamlMapper.writerWithDefaultPrettyPrinter().writeValue(out.toFile(), scenario);
                        written.add(out);
                    }
                }
            }
        }
        Files.writeString(outDir.resolve("README.generated.md"),
                "# Generated scenarios (DRAFT)\n\nGenerated from Spring app scan. Review and complete TODO placeholders before running.\n");
        return written;
    }

    private String extractBasePath(String content) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("@RequestMapping\\((?:value\\s*=\\s*)?\"([^\"]+)\"").matcher(content);
        if (m.find()) return m.group(1);
        m = java.util.regex.Pattern.compile("@RequestMapping\\(path\\s*=\\s*\"([^\"]+)\"").matcher(content);
        return m.find() ? m.group(1) : "";
    }

    private List<String[]> extractMappings(String content) {
        List<String[]> out = new ArrayList<>();
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("@(GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping)\\((?:[^)]*value\\s*=\\s*)?\"([^\"]*)\"[^)]*\\)");
        java.util.regex.Matcher m = p.matcher(content);
        while (m.find()) out.add(new String[]{m.group(1).replace("Mapping", "").toUpperCase(), m.group(2)});
        // also @RequestMapping(value="...", method=RequestMethod.GET)
        java.util.regex.Pattern p2 = java.util.regex.Pattern.compile("@RequestMapping\\((?=[^)]*method\\s*=\\s*RequestMethod\\.(GET|POST|PUT|PATCH|DELETE))(?=[^)]*(?:value|path)\\s*=\\s*\"([^\"]*)\")[^)]*\\)");
        java.util.regex.Matcher m2 = p2.matcher(content);
        while (m2.find()) out.add(new String[]{m2.group(1).toUpperCase(), m2.group(2)});
        return out;
    }

    private String normalizePath(String base, String p) {
        String b = base == null ? "" : base.trim();
        String s = p == null ? "" : p.trim();
        if (!b.startsWith("/")) b = "/" + b;
        if (b.equals("/")) b = "";
        if (!s.startsWith("/") && !s.isBlank()) s = "/" + s;
        String full = (b + s).replaceAll("//+", "/");
        return full.isBlank() ? "/" : full;
    }
}
