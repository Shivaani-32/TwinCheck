package com.twincheck.scenario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.twincheck.Redactor;
import com.twincheck.app.RunningApp;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public final class HttpCaller {
    private final ObjectMapper mapper;
    private final Redactor redactor;

    public HttpCaller(ObjectMapper mapper, Redactor redactor) {
        this.mapper = mapper;
        this.redactor = redactor;
    }

    public RecordedExchange call(RunningApp app, String stepName, String method, String path,
                                 Map<String, String> headers, JsonNode body, int timeoutSeconds) {
        return call(app, stepName, method, path, headers, body, timeoutSeconds, null);
    }

    public RecordedExchange call(RunningApp app, String stepName, String method, String path,
                                 Map<String, String> headers, JsonNode body, int timeoutSeconds,
                                 java.net.CookieHandler cookieHandler) {
        HttpClient.Builder clientBuilder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2));
        if (cookieHandler != null) {
            clientBuilder.cookieHandler(cookieHandler);
        }
        HttpClient client = clientBuilder.build();
        URI uri = app.baseUri().resolve(path);
        String bodyText = body == null ? "" : body.toString();
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(timeoutSeconds));
        headers.forEach(builder::header);
        if (body != null && headers.keySet().stream().noneMatch(k -> k.equalsIgnoreCase("Content-Type"))) {
            builder.header("Content-Type", "application/json");
        }
        builder.method(method, HttpRequest.BodyPublishers.ofString(bodyText));
        long started = System.nanoTime();
        try {
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            long elapsed = Duration.ofNanos(System.nanoTime() - started).toMillis();
            Map<String, List<String>> responseHeaders = new LinkedHashMap<>();
            response.headers().map().forEach((key, value) -> responseHeaders.put(key, List.copyOf(value)));
            Map<String, String> recordedHeaders = new LinkedHashMap<>(headers);
            return new RecordedExchange(stepName, method, path,
                    recordedHeaders, bodyText,
                    response.statusCode(), responseHeaders,
                    response.body(), elapsed);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("HTTP call failed for " + method + " " + path
                    + " against " + app.spec().name() + ": " + e.getMessage(), e);
        }
    }

    public JsonNode toJson(Object value) {
        return value == null ? null : mapper.valueToTree(value);
    }
}
