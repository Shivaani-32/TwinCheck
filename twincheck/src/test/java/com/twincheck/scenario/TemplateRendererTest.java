package com.twincheck.scenario;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateRendererTest {
    private final TemplateRenderer renderer = new TemplateRenderer();

    @Test
    void rendersVariablesInStrings() {
        assertThat(renderer.render("/accounts/{{accountId}}/deposit", Map.of("accountId", "3")))
                .isEqualTo("/accounts/3/deposit");
        assertThat(renderer.render("{{a}}-{{b}}", Map.of("a", "x", "b", "y"))).isEqualTo("x-y");
    }

    @Test
    void failsLoudlyOnUndefinedVariable() {
        assertThatThrownBy(() -> renderer.render("/accounts/{{missing}}", Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Undefined scenario variable: missing");
    }

    @Test
    void rendersVariablesInsideJsonBody() throws Exception {
        var json = new ObjectMapper().readTree("{\"id\":\"{{accountId}}\",\"nested\":[\"{{owner}}\"]}");
        assertThat(renderer.render(json, Map.of("accountId", "7", "owner", "alice")).toString())
                .isEqualTo("{\"id\":\"7\",\"nested\":[\"alice\"]}");
    }

    @Test
    void resolvesCapturesFromJsonPointerExpressions() throws Exception {
        var json = new ObjectMapper().readTree("{\"id\":3,\"rows\":[{\"amount\":4.75}]}");
        JsonPointerResolver resolver = new JsonPointerResolver();
        assertThat(resolver.resolve(json, "$.id")).isEqualTo("3");
        assertThat(resolver.resolve(json, "$.rows[0].amount")).isEqualTo("4.75");
        assertThatThrownBy(() -> resolver.resolve(json, "$.absent"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
