package com.twincheck.adversarial;

import com.twincheck.config.RunnerConfig;
import com.twincheck.scenario.Scenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdversarialGeneratorTest {

    private final AdversarialGenerator generator = new AdversarialGenerator();

    @Test
    void generatesRetryConcurrencyAndBoundaryScenarios() {
        RunnerConfig config = new RunnerConfig();
        config.setAdversarialConcurrency(8);
        config.setAdversarialIterations(3);

        List<Scenario> scenarios = generator.generate(config);

        assertThat(scenarios).extracting(Scenario::getName)
                .contains("adversarial-retry-payment",
                        "adversarial-concurrent-withdrawal",
                        "adversarial-boundary-negative-deposit",
                        "adversarial-boundary-zero-withdraw",
                        "adversarial-boundary-huge-transfer",
                        "adversarial-boundary-missing-idempotency-key",
                        "adversarial-boundary-invalid-account");

        Scenario retry = scenarios.stream()
                .filter(s -> s.getName().equals("adversarial-retry-payment")).findFirst().orElseThrow();
        assertThat(retry.getType()).isEqualTo("adversarial-retry");
        assertThat(retry.getSteps()).hasSize(2);
        assertThat(retry.getSteps().get(0).getRequest().getHeaders().get("Idempotency-Key"))
                .isEqualTo("adv-payment-key-1");
        assertThat(retry.getSteps().get(1).getRequest().getHeaders().get("Idempotency-Key"))
                .isEqualTo("adv-payment-key-1");

        Scenario concurrent = scenarios.stream()
                .filter(s -> s.getName().equals("adversarial-concurrent-withdrawal")).findFirst().orElseThrow();
        assertThat(concurrent.getType()).isEqualTo("adversarial-concurrent");
        assertThat(concurrent.getConcurrency()).isEqualTo(8);
        assertThat(concurrent.getIterations()).isEqualTo(3);
        assertThat(concurrent.getSteps()).hasSize(1);
        assertThat(concurrent.getSteps().get(0).getRequest().getPath()).isEqualTo("/accounts/1/withdraw");
    }
}
