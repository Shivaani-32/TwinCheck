package com.twincheck.compare;

import com.twincheck.scenario.JsonPointerResolver;
import com.twincheck.scenario.RecordedExchange;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseComparatorTest {
    private final ResponseComparator comparator = new ResponseComparator(new JsonPointerResolver());
    private final NormalizationRules noRules = new NormalizationRules(List.of(), List.of(), List.of());

    private RecordedExchange exchange(String body) {
        return exchange(200, body, Map.of("Content-Type", List.of("application/json")));
    }

    private RecordedExchange exchange(int status, String body) {
        return exchange(status, body, Map.of("Content-Type", List.of("application/json")));
    }

    private RecordedExchange exchange(int status, String body, Map<String, List<String>> headers) {
        return new RecordedExchange("step", "GET", "/x", Map.of(), "", status, headers, body, 5L);
    }

    private List<Difference> compare(String oldBody, String newBody) {
        return comparator.compare("s", exchange(oldBody), exchange(newBody), noRules).differences();
    }

    @Test
    void identicalResponsesProduceNoDifferences() {
        assertThat(compare("{\"id\":1,\"balance\":10.0000,\"note\":null}",
                "{\"id\":1,\"balance\":10.0000,\"note\":null}")).isEmpty();
    }

    @Test
    void detectsStatusDifference() {
        List<Difference> differences = comparator.compare("s", exchange(200, "{}"),
                exchange(500, "{}"), noRules).differences();
        assertThat(differences).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("STATUS");
            assertThat(d.oldValue()).isEqualTo("200");
            assertThat(d.newValue()).isEqualTo("500");
        });
    }

    @Test
    void detectsMissingFieldWithExactPath() {
        List<Difference> differences = compare("{\"id\":1,\"owner\":\"alice\"}", "{\"id\":1}");
        assertThat(differences).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("JSON_MISSING_FIELD");
            assertThat(d.path()).isEqualTo("$.owner");
            assertThat(d.oldValue()).isEqualTo("alice");
            assertThat(d.newValue()).isEqualTo("<absent>");
        });
    }

    @Test
    void detectsNullVersusValue() {
        List<Difference> differences = compare("{\"note\":null}", "{\"note\":\"x\"}");
        assertThat(differences).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("JSON_TYPE");
            assertThat(d.path()).isEqualTo("$.note");
        });
    }

    @Test
    void detectsTypeChangeNumberToString() {
        List<Difference> differences = compare("{\"balance\":10}", "{\"balance\":\"10\"}");
        assertThat(differences).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("JSON_TYPE");
            assertThat(d.detail()).contains("number", "string");
        });
    }

    @Test
    void detectsDateSerializationChange() {
        List<Difference> differences = compare("{\"createdAt\":\"2024-01-15 09:30:00\"}",
                "{\"createdAt\":\"2024-01-15T09:30:00\"}");
        assertThat(differences).singleElement().satisfies(d -> {
            assertThat(d.category()).isEqualTo("DATE_SERIALIZATION");
            assertThat(d.path()).isEqualTo("$.createdAt");
            assertThat(d.oldValue()).isEqualTo("2024-01-15 09:30:00");
            assertThat(d.newValue()).isEqualTo("2024-01-15T09:30:00");
        });
    }

    @Test
    void detectsNumericValueAndScaleChanges() {
        assertThat(compare("{\"amount\":10.0000}", "{\"amount\":10.0100}"))
                .anySatisfy(d -> assertThat(d.category()).isEqualTo("JSON_VALUE"));
        assertThat(compare("{\"amount\":10.0}", "{\"amount\":10.00}"))
                .anySatisfy(d -> {
                    assertThat(d.category()).isEqualTo("JSON_SCALE");
                    assertThat(d.detail()).contains("scale");
                });
    }

    @Test
    void detectsArrayLengthAndElementDifferences() {
        List<Difference> differences = compare("{\"rows\":[{\"id\":1}]}",
                "{\"rows\":[{\"id\":2},{\"id\":3}]}");
        assertThat(differences).anySatisfy(d ->
                assertThat(d.category()).isEqualTo("JSON_ARRAY_LENGTH"));
        assertThat(differences).anySatisfy(d ->
                assertThat(d.path()).isEqualTo("$.rows[0].id"));
    }

    @Test
    void honorsIgnoredHeadersAndPreservesIgnoredJsonEvidence() {
        NormalizationRules rules = new NormalizationRules(List.of("Date"), List.of("$.generated"),
                List.of());
        RecordedExchange oldExchange = exchange("{\"generated\":111,\"kept\":1}");
        RecordedExchange newExchange = exchange("{\"generated\":222,\"kept\":1}");
        ResponseComparator.Comparison comparison = comparator.compare("s", oldExchange, newExchange, rules);
        assertThat(comparison.differences()).isEmpty();
        assertThat(comparison.ignored()).singleElement().satisfies(evidence -> {
            assertThat(evidence.rule()).isEqualTo("$.generated");
            assertThat(evidence.oldValue()).isEqualTo("111");
            assertThat(evidence.newValue()).isEqualTo("222");
        });
        assertThat(comparator.compare("s",
                exchange(200, "{}", Map.of("Date", List.of("yesterday"))),
                exchange(200, "{}", Map.of("Date", List.of("today"))), rules).differences()).isEmpty();
    }

    @Test
    void detectsHeaderValueDifferenceWhenNotIgnored() {
        List<Difference> differences = comparator.compare("s",
                exchange(200, "{}", Map.of("Content-Type", List.of("application/json"))),
                exchange(200, "{}", Map.of("Content-Type", List.of("text/plain"))), noRules).differences();
        assertThat(differences).anySatisfy(d -> {
            assertThat(d.category()).isEqualTo("HEADER_VALUE");
            assertThat(d.path()).isEqualTo("headers.Content-Type");
        });
    }
}
