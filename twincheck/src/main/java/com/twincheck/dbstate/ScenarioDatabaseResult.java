package com.twincheck.dbstate;

import com.twincheck.compare.IgnoredEvidence;

import java.util.List;

/** End-state evidence for one scenario: both full snapshots and the exact differences. */
public record ScenarioDatabaseResult(String scenarioName,
                                     List<TableSnapshot> oldSnapshot,
                                     List<TableSnapshot> newSnapshot,
                                     List<DbDifference> differences,
                                     List<IgnoredEvidence> ignored) {
}
