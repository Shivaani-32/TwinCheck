package com.twincheck.scenario;

import com.twincheck.compare.Difference;
import com.twincheck.compare.IgnoredEvidence;

import java.util.List;

public record StepResult(String name, RecordedExchange oldExchange, RecordedExchange newExchange,
                         List<Difference> differences, List<IgnoredEvidence> ignored) {
}
