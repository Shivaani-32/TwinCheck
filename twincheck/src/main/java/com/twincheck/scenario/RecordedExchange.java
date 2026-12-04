package com.twincheck.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Full evidence for one HTTP request against one version. */
public record RecordedExchange(String stepName, String method, String path,
                               Map<String, String> requestHeaders, String requestBody,
                               int status, Map<String, List<String>> responseHeaders,
                               String responseBody, long durationMs) {
    // Preserve decimal scale: 10.0 and 10.00 must remain distinguishable.
    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .nodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .build();

    public RecordedExchange {
        Map<String, String> suppliedRequestHeaders = requestHeaders;
        requestHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (suppliedRequestHeaders != null) {
            requestHeaders.putAll(suppliedRequestHeaders);
        }
        Map<String, List<String>> suppliedResponseHeaders = responseHeaders;
        responseHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (suppliedResponseHeaders != null) {
            responseHeaders.putAll(suppliedResponseHeaders);
        }
    }

    public JsonNode responseJson() {
        try {
            return responseBody == null || responseBody.isBlank() ? null : MAPPER.readTree(responseBody);
        } catch (Exception e) {
            return null;
        }
    }
}
