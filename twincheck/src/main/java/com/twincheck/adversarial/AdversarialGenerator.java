package com.twincheck.adversarial;

import com.twincheck.config.RunnerConfig;
import com.twincheck.scenario.Scenario;
import com.twincheck.scenario.Scenario.HttpRequestSpec;
import com.twincheck.scenario.Scenario.ScenarioStep;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Generates adversarial scenarios from simple endpoint assumptions and the demo domain.
 * Phase 3 focuses on retries, concurrent executions and boundary/invalid inputs.
 */
@Component
public final class AdversarialGenerator {

    public List<Scenario> generate(RunnerConfig config) {
        List<Scenario> scenarios = new ArrayList<>();
        scenarios.add(retryPaymentScenario());
        scenarios.add(concurrentWithdrawalScenario(config));
        scenarios.addAll(boundaryScenarios());
        return scenarios;
    }

    /** Regression #1: retrying the same idempotent payment must not duplicate effects. */
    public Scenario retryPaymentScenario() {
        Scenario scenario = new Scenario();
        scenario.setName("adversarial-retry-payment");
        scenario.setDescription("Retries the same payment with the same Idempotency-Key. "
                + "Both versions should return the original payment and persist only one payment row.");
        scenario.setType("adversarial-retry");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("accountId", 1);
        body.put("amount", 5.00);
        body.put("reference", "adv-retry-payment");

        ScenarioStep first = paymentStep("pay-alice", "adv-payment-key-1", body);
        ScenarioStep retry = paymentStep("pay-alice-retry", "adv-payment-key-1", body);
        scenario.setSteps(List.of(first, retry));
        return scenario;
    }

    /** Regression #3: concurrent withdrawals must not overdraw an account. */
    public Scenario concurrentWithdrawalScenario(RunnerConfig config) {
        Scenario scenario = new Scenario();
        scenario.setName("adversarial-concurrent-withdrawal");
        scenario.setDescription("Fires concurrent withdrawals against the same account. "
                + "The account starts at 90.00; each withdrawal requests 50.00 so at most one should succeed. "
                + "Observed status distribution is reported as evidence (not claimed deterministic).");
        scenario.setType("adversarial-concurrent");
        scenario.setConcurrency(Math.max(2, config.getAdversarialConcurrency()));
        scenario.setIterations(Math.max(1, config.getAdversarialIterations()));

        HttpRequestSpec request = new HttpRequestSpec();
        request.setMethod("POST");
        request.setPath("/accounts/1/withdraw");
        request.setHeaders(new LinkedHashMap<>(Map.of("X-User-Id", "alice")));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", 50.00);
        body.put("reference", "adv-concurrent-withdraw");
        request.setBody(body);

        ScenarioStep step = new ScenarioStep();
        step.setName("concurrent-withdraw");
        step.setRequest(request);
        scenario.setSteps(List.of(step));
        return scenario;
    }

    /** Boundary/invalid inputs that should be handled identically. */
    public List<Scenario> boundaryScenarios() {
        List<Scenario> scenarios = new ArrayList<>();

        scenarios.add(boundary("adversarial-boundary-negative-deposit",
                "Negative deposit amount should be rejected identically.",
                "POST", "/accounts/1/deposit", Map.of("X-User-Id", "alice"),
                Map.of("amount", -1, "reference", "adv-neg-deposit")));

        scenarios.add(boundary("adversarial-boundary-zero-withdraw",
                "Zero withdrawal amount should be rejected identically.",
                "POST", "/accounts/1/withdraw", Map.of("X-User-Id", "alice"),
                Map.of("amount", 0, "reference", "adv-zero-withdraw")));

        scenarios.add(boundary("adversarial-boundary-huge-transfer",
                "Transfer amount far above balance should be rejected identically.",
                "POST", "/transfers", Map.of("X-User-Id", "alice"),
                Map.of("fromAccountId", 1, "toAccountId", 2, "amount", 99999999.99, "reference", "adv-huge-transfer")));

        scenarios.add(boundary("adversarial-boundary-missing-idempotency-key",
                "Payment without Idempotency-Key should be rejected identically.",
                "POST", "/payments", Map.of("X-User-Id", "alice"),
                Map.of("accountId", 1, "amount", 1.00, "reference", "adv-missing-key")));

        scenarios.add(boundary("adversarial-boundary-invalid-account",
                "Operations on a missing account should fail identically.",
                "GET", "/accounts/999999", Map.of("X-User-Id", "alice"), null));
        return scenarios;
    }

    private Scenario boundary(String name, String description, String method, String path,
                             Map<String, String> headers, Map<String, Object> body) {
        Scenario scenario = new Scenario();
        scenario.setName(name);
        scenario.setDescription(description);
        scenario.setType("adversarial-boundary");
        HttpRequestSpec request = new HttpRequestSpec();
        request.setMethod(method);
        request.setPath(path);
        request.setHeaders(new LinkedHashMap<>(headers));
        if (body != null) {
            request.setBody(new LinkedHashMap<>(body));
        }
        ScenarioStep step = new ScenarioStep();
        step.setName(name);
        step.setRequest(request);
        scenario.setSteps(List.of(step));
        return scenario;
    }

    private ScenarioStep paymentStep(String name, String idempotencyKey, Map<String, Object> body) {
        HttpRequestSpec request = new HttpRequestSpec();
        request.setMethod("POST");
        request.setPath("/payments");
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        headers.put("X-User-Id", "alice");
        headers.put("Idempotency-Key", idempotencyKey);
        request.setHeaders(headers);
        request.setBody(new LinkedHashMap<>(body));
        ScenarioStep step = new ScenarioStep();
        step.setName(name);
        step.setRequest(request);
        return step;
    }
}
