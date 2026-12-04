package com.twincheck.scenario;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public final class Scenario {
    private String name;
    private String description = "";
    private String type = "authored";
    private String stateType;
    private String stateProvider = "redis";
    private List<String> observedKeys = new ArrayList<>();
    private int concurrency = 1;
    private int iterations = 1;
    private List<ScenarioStep> steps = new ArrayList<>();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getStateType() {
        return stateType;
    }

    public void setStateType(String stateType) {
        this.stateType = stateType;
    }

    public String getStateProvider() {
        return stateProvider;
    }

    public void setStateProvider(String stateProvider) {
        this.stateProvider = stateProvider;
    }

    public List<String> getObservedKeys() {
        return observedKeys;
    }

    public void setObservedKeys(List<String> observedKeys) {
        this.observedKeys = observedKeys;
    }

    public int getConcurrency() {
        return concurrency;
    }

    public void setConcurrency(int concurrency) {
        this.concurrency = concurrency;
    }

    public int getIterations() {
        return iterations;
    }

    public void setIterations(int iterations) {
        this.iterations = iterations;
    }

    public List<ScenarioStep> getSteps() {
        return steps;
    }

    public void setSteps(List<ScenarioStep> steps) {
        this.steps = steps;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static final class ScenarioStep {
        private String name;
        private String target;
        private HttpRequestSpec request;
        private Map<String, String> captures = new LinkedHashMap<>();

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getTarget() {
            return target;
        }

        public void setTarget(String target) {
            this.target = target;
        }

        public HttpRequestSpec getRequest() {
            return request;
        }

        public void setRequest(HttpRequestSpec request) {
            this.request = request;
        }

        public Map<String, String> getCaptures() {
            return captures;
        }

        public void setCaptures(Map<String, String> captures) {
            this.captures = captures;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static final class HttpRequestSpec {
        private String method;
        private String path;
        private Map<String, String> headers = new LinkedHashMap<>();
        private Object body;

        public String getMethod() {
            return method;
        }

        public void setMethod(String method) {
            this.method = method;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public Map<String, String> getHeaders() {
            return headers;
        }

        public void setHeaders(Map<String, String> headers) {
            this.headers = headers;
        }

        public Object getBody() {
            return body;
        }

        public void setBody(Object body) {
            this.body = body;
        }
    }
}
