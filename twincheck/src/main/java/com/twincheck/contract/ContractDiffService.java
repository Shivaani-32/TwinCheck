package com.twincheck.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Lightweight OpenAPI/contract diff (evidence-based, not a full semantic prover). */
@Component
public final class ContractDiffService {
    private final ObjectMapper jsonMapper = new ObjectMapper();
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    public ContractDiffReport diff(Path oldSpec, Path newSpec) throws IOException {
        JsonNode oldRoot = readSpec(oldSpec);
        JsonNode newRoot = readSpec(newSpec);
        ContractDiffReport report = new ContractDiffReport();
        report.setOldSpec(oldSpec == null ? null : oldSpec.toAbsolutePath().normalize().toString());
        report.setNewSpec(newSpec == null ? null : newSpec.toAbsolutePath().normalize().toString());
        report.getLimitations().add("Contract diff is structural and evidence-based; it does not prove runtime compatibility or business equivalence.");
        report.getLimitations().add("Deep schema semantics ($ref resolution, allOf/oneOf composition, polymorphism) are compared shallowly; review complex schemas manually.");
        report.getLimitations().add("Only OpenAPI-style paths/methods/parameters/requestBody/responses are compared in this MVP.");

        Map<String, JsonNode> oldOps = operations(oldRoot);
        Map<String, JsonNode> newOps = operations(newRoot);
        Set<String> keys = new TreeSet<>();
        keys.addAll(oldOps.keySet());
        keys.addAll(newOps.keySet());

        int idx = 1;
        for (String key : keys) {
            JsonNode o = oldOps.get(key);
            JsonNode n = newOps.get(key);
            String method = key.substring(0, key.indexOf(' '));
            String path = key.substring(key.indexOf(' ') + 1);
            if (o == null) {
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "ADDED", method, path, "ENDPOINT",
                        "Endpoint added: " + key, false, null, summarizeOp(n)));
            } else if (n == null) {
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "REMOVED", method, path, "ENDPOINT",
                        "Endpoint removed: " + key, true, summarizeOp(o), null));
            } else {
                idx = compareOperation(report, idx, method, path, o, n);
            }
        }

        summarize(report);
        return report;
    }

    private int compareOperation(ContractDiffReport report, int idx, String method, String path, JsonNode oldOp, JsonNode newOp) {
        String key = method + " " + path;
        // Parameters
        Map<String, JsonNode> oldParams = paramsByName(oldOp);
        Map<String, JsonNode> newParams = paramsByName(newOp);
        Set<String> pkeys = new TreeSet<>();
        pkeys.addAll(oldParams.keySet());
        pkeys.addAll(newParams.keySet());
        for (String pk : pkeys) {
            JsonNode op = oldParams.get(pk);
            JsonNode np = newParams.get(pk);
            if (op == null) {
                boolean req = np.path("required").asBoolean(false);
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "ADDED", method, path, "PARAMETER",
                        "Parameter added: " + pk + " on " + key + (req ? " (required)" : ""),
                        req, null, summarizeParam(np)));
            } else if (np == null) {
                boolean req = op.path("required").asBoolean(false);
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "REMOVED", method, path, "PARAMETER",
                        "Parameter removed: " + pk + " from " + key, req, summarizeParam(op), null));
            } else {
                boolean oldReq = op.path("required").asBoolean(false);
                boolean newReq = np.path("required").asBoolean(false);
                if (oldReq != newReq) {
                    report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                            "C-" + idx++, "MODIFIED", method, path, "PARAMETER",
                            "Parameter required changed: " + pk + " on " + key + " (" + oldReq + " -> " + newReq + ")",
                            !oldReq && newReq, String.valueOf(oldReq), String.valueOf(newReq)));
                }
                String oldType = schemaType(op.path("schema"));
                String newType = schemaType(np.path("schema"));
                if (!Objects.equals(oldType, newType)) {
                    report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                            "C-" + idx++, "MODIFIED", method, path, "PARAMETER",
                            "Parameter schema/type changed: " + pk + " on " + key + " (" + oldType + " -> " + newType + ")",
                            true, oldType, newType));
                }
            }
        }

        // Request body
        boolean oldHasBody = oldOp.has("requestBody");
        boolean newHasBody = newOp.has("requestBody");
        if (oldHasBody != newHasBody) {
            report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                    "C-" + idx++, oldHasBody ? "REMOVED" : "ADDED", method, path, "REQUEST_BODY",
                    "Request body " + (oldHasBody ? "removed from " : "added to ") + key,
                    !oldHasBody && newOp.path("requestBody").path("required").asBoolean(false),
                    oldHasBody ? "present" : null, newHasBody ? "present" : null));
        } else if (oldHasBody) {
            boolean oldReq = oldOp.path("requestBody").path("required").asBoolean(false);
            boolean newReq = newOp.path("requestBody").path("required").asBoolean(false);
            if (oldReq != newReq) {
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "MODIFIED", method, path, "REQUEST_BODY",
                        "Request body required changed on " + key + " (" + oldReq + " -> " + newReq + ")",
                        !oldReq && newReq, String.valueOf(oldReq), String.valueOf(newReq)));
            }
            String oldSchema = schemaType(requestSchema(oldOp));
            String newSchema = schemaType(requestSchema(newOp));
            if (!Objects.equals(oldSchema, newSchema)) {
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "MODIFIED", method, path, "REQUEST_BODY",
                        "Request body schema changed on " + key + " (" + oldSchema + " -> " + newSchema + ")",
                        true, oldSchema, newSchema));
            }
        }

        // Responses
        JsonNode oldResp = oldOp.path("responses");
        JsonNode newResp = newOp.path("responses");
        Set<String> codes = new TreeSet<>();
        oldResp.fieldNames().forEachRemaining(codes::add);
        newResp.fieldNames().forEachRemaining(codes::add);
        for (String code : codes) {
            boolean oh = oldResp.has(code);
            boolean nh = newResp.has(code);
            if (!oh) {
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "ADDED", method, path, "RESPONSE",
                        "Response status added: " + code + " on " + key, false, null, code));
            } else if (!nh) {
                boolean success = code.startsWith("2");
                report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                        "C-" + idx++, "REMOVED", method, path, "RESPONSE",
                        "Response status removed: " + code + " from " + key, success, code, null));
            } else {
                String os = schemaType(responseSchema(oldResp.path(code)));
                String ns = schemaType(responseSchema(newResp.path(code)));
                if (!Objects.equals(os, ns)) {
                    report.getEndpointChanges().add(new ContractDiffReport.EndpointChange(
                            "C-" + idx++, "MODIFIED", method, path, "RESPONSE",
                            "Response schema changed: " + code + " on " + key + " (" + os + " -> " + ns + ")",
                            code.startsWith("2"), os, ns));
                }
            }
        }
        return idx;
    }

    private void summarize(ContractDiffReport report) {
        ContractDiffReport.Summary s = report.getSummary();
        for (ContractDiffReport.EndpointChange c : report.getEndpointChanges()) {
            s.setTotal(s.getTotal() + 1);
            if ("ADDED".equals(c.getChangeType())) s.setAdded(s.getAdded() + 1);
            else if ("REMOVED".equals(c.getChangeType())) s.setRemoved(s.getRemoved() + 1);
            else if ("MODIFIED".equals(c.getChangeType())) s.setModified(s.getModified() + 1);
            if (c.isBreaking()) s.setBreaking(s.getBreaking() + 1);
        }
    }

    private Map<String, JsonNode> operations(JsonNode root) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        JsonNode paths = root.path("paths");
        if (!paths.isObject()) return out;
        Iterator<String> pathNames = paths.fieldNames();
        List<String> sorted = new ArrayList<>();
        pathNames.forEachRemaining(sorted::add);
        Collections.sort(sorted);
        for (String path : sorted) {
            JsonNode item = paths.path(path);
            for (String method : List.of("get", "post", "put", "patch", "delete", "options", "head")) {
                if (item.has(method)) out.put(method.toUpperCase() + " " + path, item.path(method));
            }
        }
        return out;
    }

    private Map<String, JsonNode> paramsByName(JsonNode op) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        JsonNode params = op.path("parameters");
        if (!params.isArray()) return out;
        for (JsonNode p : params) {
            String name = p.path("name").asText("");
            String in = p.path("in").asText("");
            String k = in + ":" + name;
            if (!name.isBlank()) out.put(k, p);
        }
        return out;
    }

    private JsonNode requestSchema(JsonNode op) {
        JsonNode content = op.path("requestBody").path("content");
        if (content.has("application/json")) return content.path("application/json").path("schema");
        Iterator<String> fields = content.fieldNames();
        if (fields.hasNext()) return content.path(fields.next()).path("schema");
        return content.path("schema");
    }

    private JsonNode responseSchema(JsonNode resp) {
        JsonNode content = resp.path("content");
        if (content.has("application/json")) return content.path("application/json").path("schema");
        Iterator<String> fields = content.fieldNames();
        if (fields.hasNext()) return content.path(fields.next()).path("schema");
        return resp.path("schema");
    }

    private String schemaType(JsonNode schema) {
        if (schema == null || schema.isMissingNode() || schema.isNull() || schema.isEmpty()) return "unknown";
        if (schema.has("$ref")) return schema.path("$ref").asText();
        if (schema.has("type")) {
            String t = schema.path("type").asText();
            if ("array".equals(t)) return "array<" + schemaType(schema.path("items")) + ">";
            if ("object".equals(t) && schema.has("properties")) {
                List<String> props = new ArrayList<>();
                schema.path("properties").fieldNames().forEachRemaining(props::add);
                Collections.sort(props);
                return "object{" + String.join(",", props.stream().limit(8).toList()) + (props.size() > 8 ? ",..." : "") + "}";
            }
            return t;
        }
        if (schema.has("properties")) return "object{...}";
        return schema.toString().substring(0, Math.min(80, schema.toString().length()));
    }

    private String summarizeOp(JsonNode op) {
        String summary = op.path("summary").asText(op.path("operationId").asText(""));
        return summary.isBlank() ? "operation" : summary;
    }

    private String summarizeParam(JsonNode p) {
        return p.path("in").asText("?") + ":" + p.path("name").asText("?") + " required=" + p.path("required").asBoolean(false);
    }

    private JsonNode readSpec(Path p) throws IOException {
        if (p == null || !Files.exists(p)) throw new IOException("Spec file not found: " + p);
        String name = p.getFileName().toString().toLowerCase();
        String content = Files.readString(p);
        if (name.endsWith(".yaml") || name.endsWith(".yml")) return yamlMapper.readTree(content);
        return jsonMapper.readTree(content);
    }
}
