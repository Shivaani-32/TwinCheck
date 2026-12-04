package com.twincheck.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twincheck.compare.Difference;
import com.twincheck.compare.IgnoredEvidence;
import com.twincheck.dbstate.DbDifference;
import com.twincheck.dbstate.ScenarioDatabaseResult;
import com.twincheck.impact.ChangeInventory;
import com.twincheck.impact.ChangeItem;
import com.twincheck.impact.ImpactAnalysis;
import com.twincheck.impact.ImpactEvidencePack;
import com.twincheck.impact.RegressionCorrelation;
import com.twincheck.invariant.InvariantEvaluation;
import com.twincheck.migration.MigrationExecutionResult;
import com.twincheck.migration.MigrationScriptResult;
import com.twincheck.preservation.PreservationFinding;
import com.twincheck.preservation.PreservationResult;
import com.twincheck.scenario.RecordedExchange;
import com.twincheck.scenario.ScenarioExecutor.ScenarioResult;
import com.twincheck.scenario.StepResult;
import com.twincheck.report.FinalAssessment;
import com.twincheck.report.SqlEvidence;
import com.twincheck.schema.SchemaComparisonResult;
import com.twincheck.schema.SchemaDifference;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Writes JSON evidence and a self-contained HTML view. No JS, no external assets. */
@Component
public final class EvidenceReporter {
    private final ObjectMapper mapper = new ObjectMapper();
    private final com.twincheck.Redactor redactor;

    public EvidenceReporter() {
        this(new com.twincheck.Redactor());
    }

    public EvidenceReporter(com.twincheck.Redactor redactor) {
        this.redactor = redactor;
    }

    public void write(Path directory, RunReport report) throws IOException {
        Files.createDirectories(directory);
        RunReport redacted = redactReport(report);
        mapper.writerWithDefaultPrettyPrinter()
                .writeValue(directory.resolve("report.json").toFile(), redacted);
        Files.writeString(directory.resolve("report.html"), html(redacted), StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("junit.xml"), junitXml(redacted), StandardCharsets.UTF_8);
        mapper.writerWithDefaultPrettyPrinter()
                .writeValue(directory.resolve("report.sarif").toFile(), sarif(redacted));
    }

    private RunReport redactReport(RunReport report) {
        try {
            com.fasterxml.jackson.databind.JsonNode node = mapper.valueToTree(report);
            redactNode(node);
            return mapper.treeToValue(node, RunReport.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to redact report before writing: " + e.getMessage(), e);
        }
    }

    private void redactNode(com.fasterxml.jackson.databind.JsonNode node) {
        if (node == null) return;
        if (node.isObject()) {
            com.fasterxml.jackson.databind.node.ObjectNode obj = (com.fasterxml.jackson.databind.node.ObjectNode) node;
            java.util.List<String> fields = new java.util.ArrayList<>();
            obj.fieldNames().forEachRemaining(fields::add);
            for (String field : fields) {
                com.fasterxml.jackson.databind.JsonNode child = obj.get(field);
                if (child.isTextual()) {
                    obj.put(field, redactor.redact(child.asText()));
                } else {
                    redactNode(child);
                }
            }
        } else if (node.isArray()) {
            com.fasterxml.jackson.databind.node.ArrayNode arr = (com.fasterxml.jackson.databind.node.ArrayNode) node;
            for (int i = 0; i < arr.size(); i++) {
                com.fasterxml.jackson.databind.JsonNode child = arr.get(i);
                if (child.isTextual()) {
                    arr.set(i, com.fasterxml.jackson.databind.node.TextNode.valueOf(redactor.redact(child.asText())));
                } else {
                    redactNode(child);
                }
            }
        }
    }

    private String html(RunReport report) {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='UTF-8'>")
                .append("<title>TwinCheck report ").append(esc(report.getRunId())).append("</title>")
                .append("<style>body{font-family:system-ui,sans-serif;margin:24px;color:#222}")
                .append("table{border-collapse:collapse;margin:8px 0 20px;width:100%}")
                .append("th,td{border:1px solid #ccc;padding:6px;text-align:left;vertical-align:top}")
                .append("pre{background:#f4f4f4;padding:10px;white-space:pre-wrap;overflow-x:auto}")
                .append("details{margin:6px 0}summary{cursor:pointer;font-weight:bold}")
                .append(".diff{background:#fff0f0}.ok{color:#176b3a}</style></head><body>");
        html.append("<h1>TwinCheck differential report</h1>")
                .append("<p>Run <b>").append(esc(report.getRunId())).append("</b> from ")
                .append(esc(report.getStartedAt())).append(" to ").append(esc(report.getFinishedAt())).append("</p>");

        html.append("<h2>Summary</h2><table><tr><th>Scenarios</th><th>Steps</th><th>Differences</th><th>Regression detected</th>");
        if (report.isMigrationAware() && report.getFinalAssessment() != null) {
            html.append("<th>Migration</th><th>Schema</th><th>Data</th><th>Behaviour</th><th>Correctness</th><th>Overall upgrade verdict</th>");
        }
        html.append("</tr><tr>")
                .append("<td>").append(report.getSummary().scenariosExecuted()).append("</td><td>")
                .append(report.getSummary().stepsExecuted()).append("</td><td>")
                .append(report.getSummary().differenceCount()).append("</td><td>")
                .append(report.getSummary().regressionDetected() ? "YES" : "no").append("</td>");
        if (report.isMigrationAware() && report.getFinalAssessment() != null) {
            FinalAssessment a = report.getFinalAssessment();
            html.append("<td>").append(esc(a.getMigrationExecution())).append("</td><td>")
                    .append(esc(a.getSchemaCompatibility())).append("</td><td>")
                    .append(esc(a.getDataPreservation())).append("</td><td>")
                    .append(esc(a.getApplicationBehaviour())).append("</td><td>")
                    .append(esc(a.getBusinessCorrectness())).append("</td><td>")
                    .append(esc(a.getOverallUpgradeVerdict())).append("</td>");
        }
        html.append("</tr></table>");
        if (report.isMigrationAware() && report.getFinalAssessment() != null && report.getFinalAssessment().getSummary() != null) {
            String verdict = report.getFinalAssessment().getOverallUpgradeVerdict();
            String bg = "UNSAFE".equalsIgnoreCase(verdict) || "FAIL".equalsIgnoreCase(verdict) ? "#fff0f0" : "INCONCLUSIVE".equalsIgnoreCase(verdict) ? "#fff8e1" : "#f0fff4";
            html.append("<div style=\"padding:12px;border:1px solid #ccc;background:").append(bg)
                    .append(";margin:10px 0\"><b>Final assessment (").append(esc(verdict)).append("):</b> ")
                    .append(esc(report.getFinalAssessment().getSummary())).append("</div>");
        }
        if (report.getOperationalResilience() != null && report.getOperationalResilience().isEnabled()
                && report.getOperationalResilience().getVerdictReason() != null) {
            String v = report.getOperationalResilience().getVerdict() == null ? "" : report.getOperationalResilience().getVerdict().name();
            String bg = "FAIL".equalsIgnoreCase(v) ? "#fff0f0" : "INCONCLUSIVE".equalsIgnoreCase(v) ? "#fff8e1" : "#f0fff4";
            html.append("<div style=\"padding:12px;border:1px solid #ccc;background:").append(bg)
                    .append(";margin:10px 0\"><b>Operational verdict (").append(esc(v)).append("):</b> ")
                    .append(esc(report.getOperationalResilience().getVerdictReason())).append("</div>");
        }

        renderTopCauses(html, report);
        renderCoverage(html, report.getCoverage());
        renderCapabilities(html, report.getCapabilities());

        html.append("<h2>Versions</h2><table><tr><th>Role</th><th>Source</th><th>Java</th><th>Jar</th><th>Build log</th></tr>");
        versionRow(html, report.getOldVersion());
        versionRow(html, report.getNewVersion());
        html.append("</table><p>PostgreSQL image: ").append(esc(report.getPostgresImage()))
                .append(" — one isolated container per version. Init scripts: ")
                .append(esc(String.join(", ", report.getDatabaseScripts()))).append("</p>");

        html.append("<h2>Normalization rules (all active rules)</h2><ul>");
        report.getNormalizationRules().forEach(rule -> html.append("<li>").append(esc(rule)).append("</li>"));
        html.append("</ul>");

        html.append("<h2>Database normalization rules</h2><ul>");
        report.getDatabaseNormalizationRules().forEach(rule -> html.append("<li>").append(esc(rule)).append("</li>"));
        html.append("</ul>");

        if (report.isMigrationAware()) {
            renderMigrationAwareSections(html, report);
        }
        // SQL evidence (can be present in migration-aware runs)
        if (report.getSqlEvidence() != null && !report.getSqlEvidence().isEmpty()) {
            html.append("<h2>SQL / transaction evidence</h2>");
            for (SqlEvidence ev : report.getSqlEvidence()) {
                String q = ev.isQueryInstrumentationAvailable() ? String.valueOf(ev.getQueryCountDelta()) : "unavailable";
                html.append("<details><summary>").append(esc(ev.getScenario())).append(" / ").append(esc(ev.getVersion()))
                        .append(" (available=").append(ev.isAvailable()).append(", queries=").append(q)
                        .append(", commits=").append(ev.getCommitDelta()).append(", rollbacks=").append(ev.getRollbackDelta())
                        .append(")</summary><p>").append(esc(ev.getLimitations())).append("</p><pre>")
                        .append(esc(json(ev))).append("</pre></details>");
            }
        } else if (report.isMigrationAware()) {
            html.append("<h2>SQL / transaction evidence</h2><p>No SQL evidence collected.</p>");
        }

        html.append("<h2 id=\"findings-http\">Findings (HTTP)</h2>");
        if (report.getDifferences().isEmpty()) {
            html.append("<p class='ok'>No HTTP differences observed in this run.</p>");
        } else {
            renderDiffSummary(html, report.getDifferences(), "HTTP");
            html.append("<table class='diff'><tr><th>ID</th><th>Scenario / step</th><th>Category</th>")
                    .append("<th>JSON path</th><th>Detail</th><th>Old</th><th>New</th></tr>");
            for (Difference difference : report.getDifferences()) {
                html.append("<tr id=\"diff-").append(esc(difference.id())).append("\"><td>")
                        .append("<a href=\"#diff-").append(esc(difference.id())).append("\">").append(esc(difference.id())).append("</a></td><td>")
                        .append(esc(difference.scenario())).append(" / ").append(esc(difference.step()))
                        .append("</td><td>").append(esc(difference.category())).append("</td><td>")
                        .append(esc(difference.path())).append("</td><td>").append(esc(difference.detail()))
                        .append("</td><td><pre>").append(esc(difference.oldValue())).append("</pre></td><td><pre>")
                        .append(esc(difference.newValue())).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

        html.append("<h2 id=\"suppressed-http\">Suppressed / ignored differences (evidence preserved)</h2>");
        if (report.getIgnoredDifferences().isEmpty()) {
            html.append("<p>None.</p>");
        } else {
            html.append("<p>These differences were matched by normalization/ignore rules and excluded from regression counts, but evidence is preserved.</p>");
            html.append("<table><tr><th>Rule</th><th>Path</th><th>Reason</th><th>Old</th><th>New</th></tr>");
            for (IgnoredEvidence ignored : report.getIgnoredDifferences()) {
                html.append("<tr><td>").append(esc(ignored.rule())).append("</td><td>")
                        .append(esc(ignored.path())).append("</td><td>").append(esc(ignored.reason()))
                        .append("</td><td>").append(esc(ignored.oldValue())).append("</td><td>")
                        .append(esc(ignored.newValue())).append("</td></tr>");
            }
            html.append("</table>");
        }

        html.append("<h2 id=\"findings-db\">Findings (database end-state)</h2>");
        List<DbDifference> dbDifferences = report.getDatabaseResults().stream()
                .flatMap(result -> result.differences().stream()).toList();
        if (dbDifferences.isEmpty()) {
            html.append("<p class='ok'>No persisted-row differences in this run.</p>");
        } else {
            Map<String, Long> byCat = dbDifferences.stream().collect(java.util.stream.Collectors.groupingBy(d -> d.category() == null ? "UNKNOWN" : d.category(), java.util.stream.Collectors.counting()));
            html.append("<p><b>DB difference summary:</b> ").append(dbDifferences.size()).append(" total.</p><table><tr><th>Category</th><th>Count</th></tr>");
            byCat.entrySet().stream().sorted((a,b)->Long.compare(b.getValue(), a.getValue())).forEach(e -> html.append("<tr><td>").append(esc(e.getKey())).append("</td><td>").append(e.getValue()).append("</td></tr>"));
            html.append("</table>");
            html.append("<table class='diff'><tr><th>Scenario</th><th>Table</th><th>Primary key</th>")
                    .append("<th>Column</th><th>Category</th><th>Detail</th><th>Old</th><th>New</th></tr>");
            for (int i = 0; i < dbDifferences.size(); i++) {
                DbDifference difference = dbDifferences.get(i);
                String anchor = "db-diff-" + (i + 1);
                html.append("<tr id=\"").append(anchor).append("\"><td>").append(esc(difference.scenario())).append("</td><td>")
                        .append(esc(difference.table())).append("</td><td>")
                        .append(esc(difference.primaryKey())).append("</td><td>")
                        .append(esc(difference.column())).append("</td><td>")
                        .append(esc(difference.category())).append("</td><td>")
                        .append(esc(difference.detail())).append("</td><td><pre>")
                        .append(esc(difference.oldValue())).append("</pre></td><td><pre>")
                        .append(esc(difference.newValue())).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

        html.append("<h2 id=\"suppressed-db\">Suppressed / ignored database differences (evidence preserved)</h2>");
        List<IgnoredEvidence> dbIgnored = report.getDatabaseResults().stream()
                .flatMap(result -> result.ignored().stream()).toList();
        if (dbIgnored.isEmpty()) {
            html.append("<p>None.</p>");
        } else {
            html.append("<table><tr><th>Rule</th><th>Table.PK.Column</th><th>Reason</th><th>Old</th><th>New</th></tr>");
            for (IgnoredEvidence evidence : dbIgnored) {
                html.append("<tr><td>").append(esc(evidence.rule())).append("</td><td>")
                        .append(esc(evidence.path())).append("</td><td>")
                        .append(esc(evidence.reason())).append("</td><td>")
                        .append(esc(evidence.oldValue())).append("</td><td>")
                        .append(esc(evidence.newValue())).append("</td></tr>");
            }
            html.append("</table>");
        }

        renderImpactEvidence(html, report.getImpactEvidencePack());
        renderStateCompatibility(html, report.getStateCompatibility());
        renderOperationalResilience(html, report.getOperationalResilience());

        html.append("<h2 id=\"scenario-evidence\">Scenario evidence</h2>");
        for (ScenarioResult scenario : report.getScenarios()) {
            html.append("<h3>").append(esc(scenario.name())).append("</h3><p>")
                    .append(esc(scenario.description())).append("</p>");
            for (StepResult step : scenario.steps()) {
                html.append("<h4>Step: ").append(esc(step.name())).append("</h4>");
                if (step.differences().isEmpty()) {
                    html.append("<p class='ok'>No difference in this step.</p>");
                } else {
                    html.append("<table class='diff'><tr><th>Category</th><th>Path</th><th>Detail</th><th>Old</th><th>New</th></tr>");
                    for (Difference difference : step.differences()) {
                        html.append("<tr><td>").append(esc(difference.category())).append("</td><td>")
                                .append(esc(difference.path())).append("</td><td>")
                                .append(esc(difference.detail())).append("</td><td><pre>")
                                .append(esc(difference.oldValue())).append("</pre></td><td><pre>")
                                .append(esc(difference.newValue())).append("</pre></td></tr>");
                    }
                    html.append("</table>");
                }
                exchange(html, "OLD (" + step.oldExchange().method() + " " + step.oldExchange().path() + ")",
                        step.oldExchange());
                exchange(html, "NEW (" + step.newExchange().method() + " " + step.newExchange().path() + ")",
                        step.newExchange());
            }
            report.getDatabaseResults().stream()
                    .filter(result -> result.scenarioName().equals(scenario.name()))
                    .forEach(result -> databaseEvidence(html, result));
        }

        html.append("<h2>Limitations</h2><ul>");
        report.getLimitations().forEach(item -> html.append("<li>").append(esc(item)).append("</li>"));
        html.append("</ul></body></html>");
        return html.toString();
    }

    private void renderCoverage(StringBuilder html, CoverageReport coverage) {
        html.append("<h2>Coverage map (observed)</h2>");
        if (coverage == null) {
            html.append("<p>Coverage map not available for this report.</p>");
            return;
        }
        html.append("<p><i>Evidence-based summary of what was exercised in this run. Not proof of total application coverage.</i></p>");

        html.append("<h3>Phase coverage</h3><table><tr><th>Phase</th><th>Status</th><th>Detail</th></tr>");
        for (CoverageReport.PhaseCoverage p : coverage.getPhases() == null ? List.<CoverageReport.PhaseCoverage>of() : coverage.getPhases()) {
            html.append("<tr><td>").append(esc(p.getPhase())).append("</td><td>")
                    .append(esc(p.getStatus())).append("</td><td>")
                    .append(esc(p.getDetail())).append("</td></tr>");
        }
        html.append("</table>");

        CoverageReport.ScenarioCoverage sc = coverage.getScenarios();
        if (sc != null) {
            html.append("<h3>Scenario coverage</h3><table><tr><th>Total executed</th><th>With HTTP diffs</th><th>With DB diffs</th><th>Adversarial-style</th></tr><tr><td>")
                    .append(sc.getTotalExecuted()).append("</td><td>")
                    .append(sc.getWithHttpDifferences()).append("</td><td>")
                    .append(sc.getWithDatabaseDifferences()).append("</td><td>")
                    .append(sc.getAdversarial()).append("</td></tr></table>");
            if (sc.getScenarioNames() != null && !sc.getScenarioNames().isEmpty()) {
                html.append("<details><summary>Executed scenarios (").append(sc.getScenarioNames().size()).append(")</summary><ul>");
                for (String n : sc.getScenarioNames()) html.append("<li>").append(esc(n)).append("</li>");
                html.append("</ul></details>");
            }
        }

        html.append("<h3>Observed HTTP endpoints</h3>");
        List<CoverageReport.EndpointCoverage> endpoints = coverage.getEndpoints() == null ? List.of() : coverage.getEndpoints();
        if (endpoints.isEmpty()) {
            html.append("<p>No HTTP endpoints observed.</p>");
        } else {
            html.append("<table><tr><th>Method</th><th>Path</th><th>Hits</th><th>Scenarios</th></tr>");
            for (CoverageReport.EndpointCoverage e : endpoints) {
                html.append("<tr><td>").append(esc(e.getMethod())).append("</td><td>")
                        .append(esc(e.getPath())).append("</td><td>")
                        .append(e.getHitCount()).append("</td><td>")
                        .append(esc(String.join(", ", e.getScenarios() == null ? List.of() : e.getScenarios()))).append("</td></tr>");
            }
            html.append("</table>");
        }

        CoverageReport.DatabaseCoverage db = coverage.getDatabase();
        html.append("<h3>Observed database coverage</h3>");
        if (db == null || db.getTables() == null || db.getTables().isEmpty()) {
            html.append("<p>No database snapshot tables observed.</p>");
        } else {
            html.append("<p>Snapshot-all-tables: ").append(db.isSnapshotAllTables() ? "true" : "false")
                    .append(". Tables observed: ").append(db.getTablesObserved())
                    .append(". Max rows observed (old/new): ").append(db.getTotalRowsObservedOld())
                    .append("/").append(db.getTotalRowsObservedNew()).append(".</p>");
            html.append("<table><tr><th>Table</th><th>Columns observed</th><th>Max rows old</th><th>Max rows new</th></tr>");
            for (CoverageReport.TableCoverage t : db.getTables()) {
                html.append("<tr><td>").append(esc(t.getTable())).append("</td><td>")
                        .append(esc(String.join(", ", t.getColumnsObserved() == null ? List.of() : t.getColumnsObserved())))
                        .append("</td><td>").append(t.getMaxRowsObservedOld())
                        .append("</td><td>").append(t.getMaxRowsObservedNew()).append("</td></tr>");
            }
            html.append("</table>");
        }

        CoverageReport.InvariantCoverage inv = coverage.getInvariants();
        if (inv != null && inv.getTotal() > 0) {
            html.append("<h3>Invariant coverage</h3><table><tr><th>Total</th><th>PASS</th><th>FAIL</th><th>INCONCLUSIVE/OTHER</th></tr><tr><td>")
                    .append(inv.getTotal()).append("</td><td>").append(inv.getPassed()).append("</td><td>")
                    .append(inv.getFailed()).append("</td><td>").append(inv.getInconclusive()).append("</td></tr></table>");
        }

        if (coverage.getNotes() != null && !coverage.getNotes().isEmpty()) {
            html.append("<h3>Coverage notes</h3><ul>");
            for (String n : coverage.getNotes()) html.append("<li>").append(esc(n)).append("</li>");
            html.append("</ul>");
        }
    }

    private void renderTopCauses(StringBuilder html, RunReport report) {
        List<String> causes = new ArrayList<>();
        if (report.getSummary() != null) {
            if (report.getSummary().differenceCount() > 0) {
                causes.add(report.getSummary().differenceCount() + " HTTP/DB difference(s) observed across executed scenarios.");
            }
            if (report.getSummary().regressionDetected()) {
                causes.add("Regression detected by summary (differences or failing checks).");
            }
        }
        if (report.getFinalAssessment() != null) {
            FinalAssessment a = report.getFinalAssessment();
            if (a.getOverallUpgradeVerdict() != null && !"SAFE".equalsIgnoreCase(a.getOverallUpgradeVerdict())) {
                causes.add("Migration-aware verdict: " + a.getOverallUpgradeVerdict() + (a.getSummary() == null ? "" : " — " + a.getSummary()));
            }
        }
        if (report.getOperationalResilience() != null && report.getOperationalResilience().isEnabled()) {
            String v = report.getOperationalResilience().getVerdict() == null ? "" : report.getOperationalResilience().getVerdict().name();
            if ("FAIL".equalsIgnoreCase(v) || "INCONCLUSIVE".equalsIgnoreCase(v)) {
                causes.add("Operational resilience: " + v + (report.getOperationalResilience().getVerdictReason() == null ? "" : " — " + report.getOperationalResilience().getVerdictReason()));
            }
        }
        if (report.getDifferences() != null && !report.getDifferences().isEmpty()) {
            Map<String, Long> byCat = report.getDifferences().stream().collect(java.util.stream.Collectors.groupingBy(d -> d.category() == null ? "UNKNOWN" : d.category(), java.util.stream.Collectors.counting()));
            String top = byCat.entrySet().stream().sorted((a,b)->Long.compare(b.getValue(), a.getValue())).limit(4)
                    .map(e -> e.getKey() + " (" + e.getValue() + ")").collect(java.util.stream.Collectors.joining(", "));
            causes.add("Top HTTP difference categories: " + top + ".");
        }
        if (causes.isEmpty()) {
            causes.add("No blocking issues detected in the checks that ran. Review NOT_RUN/UNAVAILABLE phases for gaps.");
        }
        html.append("<h2 id=\"top-causes\">Why this verdict / top causes</h2><ul>");
        for (String c : causes) html.append("<li>").append(esc(c)).append("</li>");
        html.append("</ul>");
        html.append("<p>Evidence links: <a href=\"#findings-http\">Findings (HTTP)</a>, <a href=\"#findings-db\">Database findings</a>, <a href=\"#suppressed-http\">Suppressed/ignored</a>, <a href=\"#scenario-evidence\">Scenario evidence</a>.</p>");
    }

    private void renderDiffSummary(StringBuilder html, List<Difference> diffs, String label) {
        Map<String, Long> byCat = diffs.stream().collect(java.util.stream.Collectors.groupingBy(d -> d.category() == null ? "UNKNOWN" : d.category(), java.util.stream.Collectors.counting()));
        html.append("<p><b>").append(esc(label)).append(" difference summary:</b> ").append(diffs.size()).append(" total.</p>");
        html.append("<table><tr><th>Category</th><th>Count</th></tr>");
        byCat.entrySet().stream().sorted((a,b)->Long.compare(b.getValue(), a.getValue())).forEach(e ->
                html.append("<tr><td>").append(esc(e.getKey())).append("</td><td>").append(e.getValue()).append("</td></tr>"));
        html.append("</table>");
    }

    private void renderCapabilities(StringBuilder html, CapabilityReport caps) {
        html.append("<h2>Capabilities / adapters</h2>");
        if (caps == null || caps.getCapabilities() == null || caps.getCapabilities().isEmpty()) {
            html.append("<p>No capability information available.</p>");
            return;
        }
        html.append("<table><tr><th>Capability</th><th>Status</th><th>Detail</th></tr>");
        for (CapabilityReport.Capability c : caps.getCapabilities()) {
            html.append("<tr><td>").append(esc(c.getName())).append("</td><td>")
                    .append(esc(c.getStatus())).append("</td><td>")
                    .append(esc(c.getDetail())).append("</td></tr>");
        }
        html.append("</table>");
    }

    private void renderMigrationAwareSections(StringBuilder html, RunReport report) {
        // Migration execution
        html.append("<h2>Migration execution</h2>");
        MigrationExecutionResult mig = report.getMigrationExecution();
        if (mig == null) {
            html.append("<p>Not run.</p>");
        } else {
            html.append("<table><tr><th>Executor</th><th>Success</th><th>Total duration (ms)</th><th>Target</th><th>Error</th></tr><tr>")
                    .append("<td>").append(esc(mig.getExecutor())).append("</td><td>")
                    .append(mig.isSuccess()).append("</td><td>")
                    .append(mig.getTotalDurationMs()).append("</td><td>")
                    .append(esc(mig.getTargetJdbcUrl())).append("</td><td><pre>")
                    .append(esc(mig.getError())).append("</pre></td></tr></table>");
            html.append("<h3>Migration scripts</h3><table><tr><th>Order</th><th>Script</th><th>Duration (ms)</th><th>Success</th><th>Error</th></tr>");
            for (MigrationScriptResult sr : mig.getScripts()) {
                html.append("<tr><td>").append(sr.order()).append("</td><td>")
                        .append(esc(sr.script())).append("</td><td>").append(sr.durationMs())
                        .append("</td><td>").append(sr.success()).append("</td><td><pre>")
                        .append(esc(sr.error())).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

        // Schema evolution
        html.append("<h2>Schema evolution</h2>");
        SchemaComparisonResult schema = report.getSchemaEvolution();
        if (schema == null) {
            html.append("<p>Not run.</p>");
        } else {
            html.append("<details><summary>Pre-migration schema</summary><pre>").append(esc(json(schema.getPreMigration()))).append("</pre></details>");
            html.append("<details><summary>Post-migration schema</summary><pre>").append(esc(json(schema.getPostMigration()))).append("</pre></details>");
            if (schema.getDifferences() == null || schema.getDifferences().isEmpty()) {
                html.append("<p class='ok'>No schema differences detected.</p>");
            } else {
                html.append("<table class='diff'><tr><th>Table</th><th>Object</th><th>Category</th><th>Classification</th><th>Detail</th><th>Old</th><th>New</th></tr>");
                for (SchemaDifference d : schema.getDifferences()) {
                    html.append("<tr><td>").append(esc(d.table())).append("</td><td>").append(esc(d.object()))
                            .append("</td><td>").append(esc(d.category())).append("</td><td>")
                            .append(esc(d.classification())).append("</td><td>").append(esc(d.detail()))
                            .append("</td><td><pre>").append(esc(d.oldValue())).append("</pre></td><td><pre>")
                            .append(esc(d.newValue())).append("</pre></td></tr>");
                }
                html.append("</table>");
            }
        }

        // Data preservation
        html.append("<h2>Data preservation</h2>");
        PreservationResult pres = report.getDataPreservation();
        if (pres == null || pres.getContracts() == null || pres.getContracts().isEmpty()) {
            html.append("<p>No preservation contracts configured.</p>");
        } else {
            for (PreservationResult.ContractResult c : pres.getContracts()) {
                html.append("<h3>Contract: ").append(esc(c.getTable())).append(" (PK ").append(esc(c.getPrimaryKey())).append(")</h3>");
                html.append("<table><tr><th>Passed</th><th>Pre rows</th><th>Post rows</th><th>Preserved fields</th></tr><tr>")
                        .append("<td>").append(c.isPassed()).append("</td><td>")
                        .append(c.getPreMigrationRowCount()).append("</td><td>")
                        .append(c.getPostMigrationRowCount()).append("</td><td>")
                        .append(esc(String.join(", ", c.getPreservedFields()))).append("</td></tr></table>");
                if (c.getFindings() == null || c.getFindings().isEmpty()) {
                    html.append("<p class='ok'>No preservation findings.</p>");
                } else {
                    html.append("<table class='diff'><tr><th>PK</th><th>Field</th><th>Category</th><th>Classification</th><th>Detail</th><th>Expected</th><th>Observed</th></tr>");
                    for (PreservationFinding f : c.getFindings()) {
                        html.append("<tr><td>").append(esc(f.primaryKey())).append("</td><td>")
                                .append(esc(f.field())).append("</td><td>").append(esc(f.category()))
                                .append("</td><td>").append(esc(f.classification())).append("</td><td>")
                                .append(esc(f.detail())).append("</td><td><pre>").append(esc(f.expectedValue()))
                                .append("</pre></td><td><pre>").append(esc(f.observedValue())).append("</pre></td></tr>");
                    }
                    html.append("</table>");
                }
            }
        }

        // Invariants
        html.append("<h2>Business correctness / invariants</h2>");
        List<InvariantEvaluation> invs = report.getInvariantResults();
        if (invs == null || invs.isEmpty()) {
            html.append("<p>No invariants evaluated.</p>");
        } else {
            html.append("<table><tr><th>Name</th><th>Severity</th><th>Classification</th><th>Old</th><th>New</th><th>Detail</th></tr>");
            for (InvariantEvaluation inv : invs) {
                String oldStatus = inv.getOldVersion() == null ? "?" : (inv.getOldVersion().isInconclusive() ? "INCONCLUSIVE" : inv.getOldVersion().isPassed() ? "PASS" : "FAIL(" + inv.getOldVersion().getViolatingRowCount() + ")");
                String newStatus = inv.getNewVersion() == null ? "?" : (inv.getNewVersion().isInconclusive() ? "INCONCLUSIVE" : inv.getNewVersion().isPassed() ? "PASS" : "FAIL(" + inv.getNewVersion().getViolatingRowCount() + ")");
                html.append("<tr><td>").append(esc(inv.getName())).append("</td><td>").append(esc(inv.getSeverity()))
                        .append("</td><td>").append(esc(inv.getClassification())).append("</td><td>")
                        .append(esc(oldStatus)).append("</td><td>").append(esc(newStatus))
                        .append("</td><td><pre>").append(esc(inv.getDetail())).append("\nOLD: ")
                        .append(esc(json(inv.getOldVersion()))).append("\nNEW: ")
                        .append(esc(json(inv.getNewVersion()))).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

    }

    private void renderStateCompatibility(StringBuilder html, com.twincheck.statecompat.StateCompatibilityReport report) {
        if (report == null || !report.isEnabled()) return;
        html.append("<h2>State compatibility (Phase 6A)</h2>");
        html.append("<p>Provider: ").append(esc(report.getProvider()))
                .append(", TTL tolerance: ").append(report.getTtlToleranceSeconds()).append("s</p>");
        if (report.getEntries() == null || report.getEntries().isEmpty()) {
            html.append("<p>No state compatibility entries.</p>");
        } else {
            html.append("<table><tr><th>Scenario</th><th>State type</th><th>Direction</th><th>Writer</th><th>Reader</th><th>Verdict</th><th>Reason codes</th><th>Control</th><th>Detail</th></tr>");
            for (com.twincheck.statecompat.StateCompatibilityReport.Entry e : report.getEntries()) {
                String control = e.getControl() == null ? "" : e.getControl().getDirection() + "=" + e.getControl().getVerdict();
                html.append("<tr><td>").append(esc(e.getScenario())).append("</td><td>")
                        .append(esc(e.getStateType())).append("</td><td>")
                        .append(esc(e.getDirection())).append("</td><td>")
                        .append(esc(e.getWriterVersion())).append("</td><td>")
                        .append(esc(e.getReaderVersion())).append("</td><td>")
                        .append(esc(e.getVerdict())).append("</td><td>")
                        .append(esc(String.join(", ", e.getReasonCodes() == null ? List.of() : e.getReasonCodes())))
                        .append("</td><td>").append(esc(control)).append("</td><td><pre>")
                        .append(esc(e.getDetail())).append("</pre></td></tr>");
            }
            html.append("</table>");
            for (com.twincheck.statecompat.StateCompatibilityReport.Entry e : report.getEntries()) {
                html.append("<details><summary>").append(esc(e.getScenario())).append(" / ")
                        .append(esc(e.getDirection())).append(" / ").append(esc(e.getVerdict()))
                        .append("</summary>");
                html.append("<h4>Steps</h4><table><tr><th>Name</th><th>Target</th><th>Method</th><th>Path</th><th>Status</th><th>Outcome</th><th>Detail</th></tr>");
                for (com.twincheck.statecompat.StateCompatibilityReport.StepEvidence s : e.getSteps() == null ? List.<com.twincheck.statecompat.StateCompatibilityReport.StepEvidence>of() : e.getSteps()) {
                    html.append("<tr><td>").append(esc(s.getName())).append("</td><td>").append(esc(s.getTarget()))
                            .append("</td><td>").append(esc(s.getMethod())).append("</td><td>").append(esc(s.getPath()))
                            .append("</td><td>").append(s.getStatus()).append("</td><td>").append(esc(s.getOutcome()))
                            .append("</td><td>").append(esc(s.getDetail())).append("</td></tr>");
                }
                html.append("</table>");
                html.append("<h4>Observed state metadata</h4><table><tr><th>Key</th><th>Type</th><th>TTL(s)</th><th>Size(bytes)</th><th>Hash</th><th>Status</th><th>Detail</th></tr>");
                for (com.twincheck.statecompat.StateCompatibilityReport.StateObservation o : e.getObservations() == null ? List.<com.twincheck.statecompat.StateCompatibilityReport.StateObservation>of() : e.getObservations()) {
                    html.append("<tr><td>").append(esc(o.getKey())).append("</td><td>").append(esc(o.getDataType()))
                            .append("</td><td>").append(o.getTtlSeconds()).append("</td><td>").append(o.getSizeBytes())
                            .append("</td><td>").append(esc(o.getValueHash())).append("</td><td>").append(esc(o.getStatus()))
                            .append("</td><td>").append(esc(o.getDetail())).append("</td></tr>");
                }
                html.append("</table>");
                if (e.getDifferences() != null && !e.getDifferences().isEmpty()) {
                    html.append("<h4>Differences</h4><ul>");
                    for (String d : e.getDifferences()) html.append("<li>").append(esc(d)).append("</li>");
                    html.append("</ul>");
                }
                html.append("</details>");
            }
        }
        if (report.getLimitations() != null && !report.getLimitations().isEmpty()) {
            html.append("<h3>State compatibility limitations</h3><ul>");
            for (String l : report.getLimitations()) html.append("<li>").append(esc(l)).append("</li>");
            html.append("</ul>");
        }
    }

    private void renderImpactEvidence(StringBuilder html, ImpactEvidencePack pack) {
        if (pack == null) return;
        html.append("<h2>Upgrade impact evidence pack (Phase 5)</h2>");
        html.append("<p>Deterministic change inventory and regression correlation. <b>Correlation does not prove causation.</b></p>");

        ChangeInventory inv = pack.getChangeInventory();
        if (inv != null) {
            html.append("<h3>Change inventory</h3>");
            html.append("<p>Old: ").append(esc(inv.getOldSource())).append("<br>New: ").append(esc(inv.getNewSource())).append("</p>");
            ChangeInventory.Summary s = inv.getSummary();
            if (s != null) {
                html.append("<table><tr><th>Dependencies</th><th>Runtime/build</th><th>Config</th><th>Source</th><th>Migration scripts</th><th>Total</th></tr><tr>")
                        .append("<td>").append(s.dependencyChanges()).append("</td><td>")
                        .append(s.runtimeChanges()).append("</td><td>")
                        .append(s.configChanges()).append("</td><td>")
                        .append(s.sourceCodeChanges()).append("</td><td>")
                        .append(s.migrationScriptChanges()).append("</td><td>")
                        .append(s.totalChanges()).append("</td></tr></table>");
            }
            renderChangeTable(html, "Dependency changes", inv.getDependencyChanges());
            renderChangeTable(html, "Runtime/build changes", inv.getRuntimeChanges());
            renderChangeTable(html, "Config changes", inv.getConfigChanges());
            renderChangeTable(html, "Source-code changes", inv.getSourceCodeChanges());
            renderChangeTable(html, "Migration script changes", inv.getMigrationScriptChanges());
        }

        html.append("<h3>Regression correlations</h3>");
        if (pack.getCorrelations() == null || pack.getCorrelations().isEmpty()) {
            html.append("<p>No evidence-backed regression correlations were produced. ");
            html.append("Correlations are emitted only when they reference an actual regression and an actual detected change.</p>");
        } else {
            html.append("<table><tr><th>ID</th><th>Classification</th><th>Regression</th><th>Changes</th><th>Impacted areas</th><th>Rationale / uncertainty</th></tr>");
            for (RegressionCorrelation c : pack.getCorrelations()) {
                RegressionCorrelation.RegressionRef r = c.getRegression();
                String reg = r == null ? "" : r.source() + " " + r.id() + " [" + safe(r.category()) + "] " + safe(r.detail());
                String changes = c.getChanges() == null ? "" : c.getChanges().stream()
                        .map(ch -> ch.changeId() + " (" + safe(ch.changeType()) + " " + safe(ch.path()) + ")")
                        .reduce((a, b) -> a + "; " + b).orElse("");
                RegressionCorrelation.ImpactedArea ia = c.getImpacted();
                String impacted = ia == null ? "" : "scenarios=" + ia.getScenarios() + ", endpoints=" + ia.getEndpoints()
                        + ", tables=" + ia.getTables() + ", columns=" + ia.getColumns()
                        + ", invariants=" + ia.getInvariants() + ", components=" + ia.getComponents();
                String rationale = safe(c.getRationale()) + "\nUncertainty: " + safe(c.getUncertainty())
                        + "\nEvidence: " + String.join(" | ", c.getSupportingEvidence() == null ? List.of() : c.getSupportingEvidence());
                html.append("<tr><td>").append(esc(c.getId())).append("</td><td>")
                        .append(esc(c.getClassification())).append("</td><td><pre>")
                        .append(esc(reg)).append("\npath=").append(esc(r == null ? "" : r.path()))
                        .append("\nold=").append(esc(r == null ? "" : r.oldValue()))
                        .append("\nnew=").append(esc(r == null ? "" : r.newValue()))
                        .append("</pre></td><td><pre>").append(esc(changes))
                        .append("</pre></td><td><pre>").append(esc(impacted))
                        .append("</pre></td><td><pre>").append(esc(rationale)).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

        ImpactAnalysis ia = pack.getImpactAnalysis();
        if (ia != null) {
            html.append("<h3>Impact analysis</h3><table><tr><th>Endpoints</th><th>Tables</th><th>Columns</th><th>Invariants</th><th>Scenarios</th><th>Components</th></tr><tr>")
                    .append("<td>").append(esc(String.join(", ", ia.getAffectedEndpoints()))).append("</td><td>")
                    .append(esc(String.join(", ", ia.getAffectedTables()))).append("</td><td>")
                    .append(esc(String.join(", ", ia.getAffectedColumns()))).append("</td><td>")
                    .append(esc(String.join(", ", ia.getAffectedInvariants()))).append("</td><td>")
                    .append(esc(String.join(", ", ia.getAffectedScenarios()))).append("</td><td>")
                    .append(esc(String.join(", ", ia.getAffectedComponents()))).append("</td></tr></table>");
        }

        if (pack.getLimitations() != null && !pack.getLimitations().isEmpty()) {
            html.append("<h3>Impact analysis limitations</h3><ul>");
            for (String l : pack.getLimitations()) html.append("<li>").append(esc(l)).append("</li>");
            html.append("</ul>");
        }
    }

    private void renderChangeTable(StringBuilder html, String title, List<ChangeItem> items) {
        html.append("<details><summary>").append(esc(title)).append(" (").append(items == null ? 0 : items.size()).append(")</summary>");
        if (items == null || items.isEmpty()) {
            html.append("<p>None.</p></details>");
            return;
        }
        html.append("<table><tr><th>ID</th><th>Kind</th><th>Type</th><th>Path</th><th>Detail</th><th>Old</th><th>New</th></tr>");
        for (ChangeItem i : items) {
            html.append("<tr><td>").append(esc(i.id())).append("</td><td>").append(esc(i.kind()))
                    .append("</td><td>").append(esc(i.changeType())).append("</td><td>")
                    .append(esc(i.path())).append("</td><td><pre>").append(esc(i.detail()))
                    .append("</pre></td><td><pre>").append(esc(i.oldValue()))
                    .append("</pre></td><td><pre>").append(esc(i.newValue())).append("</pre></td></tr>");
        }
        html.append("</table></details>");
    }

    private String safe(String s) { return s == null ? "" : s; }

    private void versionRow(StringBuilder html, RunReport.VersionInfo version) {
        html.append("<tr><td>").append(esc(version.role())).append("</td><td>")
                .append(esc(version.sourcePath())).append("</td><td>")
                .append(esc(version.javaExecutable())).append("</td><td>")
                .append(esc(version.jarPath())).append("</td><td>")
                .append(esc(version.buildLog())).append("</td></tr>");
    }

    private void databaseEvidence(StringBuilder html, ScenarioDatabaseResult result) {
        html.append("<h4>Database end-state</h4>");
        html.append("<details><summary>OLD rows</summary><pre>").append(esc(json(result.oldSnapshot())))
                .append("</pre></details>");
        html.append("<details><summary>NEW rows</summary><pre>").append(esc(json(result.newSnapshot())))
                .append("</pre></details>");
        if (result.differences().isEmpty()) {
            html.append("<p class='ok'>No persisted-row differences for this scenario.</p>");
        } else {
            html.append("<table class='diff'><tr><th>Table</th><th>PK</th><th>Column</th><th>Category</th>")
                    .append("<th>Old</th><th>New</th></tr>");
            for (DbDifference difference : result.differences()) {
                html.append("<tr><td>").append(esc(difference.table())).append("</td><td>")
                        .append(esc(difference.primaryKey())).append("</td><td>")
                        .append(esc(difference.column())).append("</td><td>")
                        .append(esc(difference.category())).append("</td><td><pre>")
                        .append(esc(difference.oldValue())).append("</pre></td><td><pre>")
                        .append(esc(difference.newValue())).append("</pre></td></tr>");
            }
            html.append("</table>");
        }
        if (!result.ignored().isEmpty()) {
            html.append("<details><summary>Ignored / normalized database differences (evidence preserved)</summary>");
            html.append("<table><tr><th>Rule</th><th>Path</th><th>Reason</th><th>Old</th><th>New</th></tr>");
            for (IgnoredEvidence evidence : result.ignored()) {
                html.append("<tr><td>").append(esc(evidence.rule())).append("</td><td>")
                        .append(esc(evidence.path())).append("</td><td>")
                        .append(esc(evidence.reason())).append("</td><td>")
                        .append(esc(evidence.oldValue())).append("</td><td>")
                        .append(esc(evidence.newValue())).append("</td></tr>");
            }
            html.append("</table></details>");
        }
    }

    private void renderOperationalResilience(StringBuilder html, com.twincheck.operational.OperationalResilienceReport report) {
        if (report == null || !report.isEnabled()) return;
        html.append("<h2>Operational resilience (Phase 7)</h2>");
        html.append("<p><b>Verdict:</b> ").append(esc(String.valueOf(report.getVerdict())))
                .append(" — ").append(esc(report.getVerdictReason())).append("</p>");
        html.append("<p>Operational verdicts are separate from functional, database, and state compatibility verdicts.</p>");

        html.append("<h3>Workload configuration</h3><pre>").append(esc(json(report.getWorkloadConfig()))).append("</pre>");
        html.append("<h3>Environment and measurement details</h3><pre>").append(esc(json(report.getEnvironment()))).append("</pre>");
        html.append("<p>Enabled categories: ").append(esc(String.valueOf(report.getEnabledCategories()))).append("</p>");

        html.append("<h3>Old/new summary</h3><table><tr><th>Version</th><th>Runs</th><th>Measured requests</th><th>Successful ops</th><th>Failed ops</th><th>Throughput/s</th><th>P50 ms</th><th>P95 ms</th><th>P99 ms</th><th>Error rate</th><th>Confidence</th></tr>");
        renderVersionSummaryRow(html, "old", report.getOldSummary());
        renderVersionSummaryRow(html, "new", report.getNewSummary());
        html.append("</table>");

        html.append("<h3>Latency, throughput and resource comparisons</h3><table><tr><th>Category</th><th>Metric</th><th>Old</th><th>New</th><th>Delta</th><th>Delta %</th><th>Unit</th><th>Status</th><th>Samples(old/new)</th><th>Detail</th></tr>");
        for (var c : report.getComparisons() == null ? java.util.List.<com.twincheck.operational.OperationalResilienceReport.MetricComparison>of() : report.getComparisons()) {
            html.append("<tr><td>").append(esc(c.getCategory())).append("</td><td>").append(esc(c.getMetric()))
                    .append("</td><td>").append(c.getOldValue()).append("</td><td>").append(c.getNewValue())
                    .append("</td><td>").append(c.getAbsoluteDelta()).append("</td><td>").append(c.getRelativeDeltaPercent())
                    .append("</td><td>").append(esc(c.getUnit())).append("</td><td>").append(esc(c.getStatus()))
                    .append("</td><td>").append(c.getSampleSizeOld()).append("/").append(c.getSampleSizeNew())
                    .append("</td><td>").append(esc(c.getDetail())).append("</td></tr>");
        }
        html.append("</table>");

        html.append("<h3>Work amplification metrics</h3><table><tr><th>Metric</th><th>Old/op</th><th>New/op</th><th>Delta</th><th>Delta %</th><th>Unit</th><th>Status</th><th>Successful ops(old/new)</th><th>Confidence</th><th>Detail</th></tr>");
        for (var f : report.getWorkAmplification() == null ? java.util.List.<com.twincheck.operational.OperationalResilienceReport.WorkAmplificationFinding>of() : report.getWorkAmplification()) {
            html.append("<tr><td>").append(esc(f.getMetric())).append("</td><td>").append(f.getOldPerOperation())
                    .append("</td><td>").append(f.getNewPerOperation()).append("</td><td>").append(f.getAbsoluteDelta())
                    .append("</td><td>").append(f.getRelativeDeltaPercent()).append("</td><td>").append(esc(f.getUnit()))
                    .append("</td><td>").append(esc(f.getStatus())).append("</td><td>").append(f.getOldSuccessfulOperations())
                    .append("/").append(f.getNewSuccessfulOperations()).append("</td><td>").append(esc(f.getConfidence()))
                    .append("</td><td>").append(esc(f.getDetail())).append("</td></tr>");
        }
        html.append("</table>");

        html.append("<h3>Correctness under stress</h3>");
        var cs = report.getCorrectness();
        if (cs != null) {
            html.append("<p><b>Verdict:</b> ").append(esc(String.valueOf(cs.getVerdict()))).append(" — ").append(esc(cs.getDetail())).append("</p>");
            html.append("<table><tr><th>Name</th><th>Category</th><th>Verdict</th><th>Detail</th><th>Evidence</th></tr>");
            for (var check : cs.getChecks() == null ? java.util.List.<com.twincheck.operational.OperationalResilienceReport.CorrectnessCheck>of() : cs.getChecks()) {
                html.append("<tr><td>").append(esc(check.getName())).append("</td><td>").append(esc(check.getCategory()))
                        .append("</td><td>").append(esc(String.valueOf(check.getVerdict()))).append("</td><td>")
                        .append(esc(check.getDetail())).append("</td><td><pre>").append(esc(check.getEvidence())).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

        html.append("<h3>Regression classifications</h3>");
        if (report.getRegressions() == null || report.getRegressions().isEmpty()) {
            html.append("<p class='ok'>No operational regressions detected.</p>");
        } else {
            html.append("<table class='diff'><tr><th>Type</th><th>Verdict</th><th>Metric</th><th>Old</th><th>New</th><th>Threshold</th><th>Confidence</th><th>Detail</th><th>Evidence</th></tr>");
            for (var r : report.getRegressions()) {
                html.append("<tr><td>").append(esc(String.valueOf(r.getType()))).append("</td><td>").append(esc(String.valueOf(r.getVerdict())))
                        .append("</td><td>").append(esc(r.getMetric())).append("</td><td>").append(r.getOldValue())
                        .append("</td><td>").append(r.getNewValue()).append("</td><td>").append(r.getThreshold())
                        .append("</td><td>").append(esc(r.getConfidence())).append("</td><td>").append(esc(r.getDetail()))
                        .append("</td><td><pre>").append(esc(String.join("\n", r.getEvidence() == null ? java.util.List.of() : r.getEvidence()))).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

        html.append("<h3>Phase 5 change correlations</h3>");
        if (report.getAttributions() == null || report.getAttributions().isEmpty()) {
            html.append("<p>No Phase 5 change attributions were produced for detected operational regressions.</p>");
        } else {
            html.append("<table><tr><th>Regression</th><th>Classification</th><th>Change</th><th>Path</th><th>Rationale</th><th>Uncertainty</th><th>Evidence</th></tr>");
            for (var a : report.getAttributions()) {
                html.append("<tr><td>").append(esc(String.valueOf(a.getRegressionType()))).append("</td><td>")
                        .append(esc(String.valueOf(a.getClassification()))).append("</td><td>")
                        .append(esc(a.getChangeId())).append(" ").append(esc(a.getChangeType())).append("</td><td>")
                        .append(esc(a.getChangePath())).append("</td><td>").append(esc(a.getRationale()))
                        .append("</td><td>").append(esc(a.getUncertainty())).append("</td><td><pre>")
                        .append(esc(String.join("\n", a.getEvidence() == null ? java.util.List.of() : a.getEvidence()))).append("</pre></td></tr>");
            }
            html.append("</table>");
        }

        if (report.getUnavailableMeasurements() != null && !report.getUnavailableMeasurements().isEmpty()) {
            html.append("<h3>Unavailable instrumentation / measurements</h3><ul>");
            for (String u : report.getUnavailableMeasurements()) html.append("<li>").append(esc(u)).append("</li>");
            html.append("</ul>");
        }
        if (report.getRecommendations() != null && !report.getRecommendations().isEmpty()) {
            html.append("<h3>Recommendations</h3><ul>");
            for (String r : report.getRecommendations()) html.append("<li>").append(esc(r)).append("</li>");
            html.append("</ul>");
        }
        if (report.getLimitations() != null && !report.getLimitations().isEmpty()) {
            html.append("<h3>Limitations</h3><ul>");
            for (String l : report.getLimitations()) html.append("<li>").append(esc(l)).append("</li>");
            html.append("</ul>");
        }
        if (report.getInstrumentationOverhead() != null && !report.getInstrumentationOverhead().isEmpty()) {
            html.append("<h3>Instrumentation overhead</h3><pre>").append(esc(json(report.getInstrumentationOverhead()))).append("</pre>");
        }
        html.append("<details><summary>Raw operational report JSON</summary><pre>").append(esc(json(report))).append("</pre></details>");
    }

    private void renderVersionSummaryRow(StringBuilder html, String version, com.twincheck.operational.OperationalResilienceReport.VersionSummary s) {
        if (s == null) return;
        html.append("<tr><td>").append(esc(version)).append("</td><td>").append(s.getRunCount())
                .append("</td><td>").append(s.getTotalMeasuredRequests()).append("</td><td>")
                .append(s.getTotalSuccessfulOperations()).append("</td><td>").append(s.getTotalFailedOperations())
                .append("</td><td>").append(s.getThroughputPerSecond()).append("</td><td>").append(s.getP50LatencyMs())
                .append("</td><td>").append(s.getP95LatencyMs()).append("</td><td>").append(s.getP99LatencyMs())
                .append("</td><td>").append(s.getErrorRate()).append("</td><td>").append(esc(s.getConfidence())).append("</td></tr>");
    }

    private String json(Object value) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception e) {
            return "<unavailable>";
        }
    }

    private void exchange(StringBuilder html, String label, RecordedExchange exchange) {
        html.append("<details><summary>").append(esc(label)).append(" — HTTP ")
                .append(exchange.status()).append(" (").append(exchange.durationMs()).append(" ms)</summary>")
                .append("<h5>Request headers</h5><pre>").append(esc(exchange.requestHeaders().toString()))
                .append("</pre><h5>Request body</h5><pre>").append(esc(exchange.requestBody()))
                .append("</pre><h5>Response headers</h5><pre>").append(esc(exchange.responseHeaders().toString()))
                .append("</pre><h5>Response body</h5><pre>").append(esc(exchange.responseBody()))
                .append("</pre></details>");
    }

    private String junitXml(RunReport report) {
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        int tests = 0;
        int failures = 0;
        int errors = 0;
        StringBuilder cases = new StringBuilder();

        // Scenario cases
        for (ScenarioResult sr : report.getScenarios() == null ? List.<ScenarioResult>of() : report.getScenarios()) {
            tests++;
            int httpDiffs = sr.differences() == null ? 0 : sr.differences().size();
            int dbDiffs = 0;
            if (report.getDatabaseResults() != null) {
                for (ScenarioDatabaseResult dbr : report.getDatabaseResults()) {
                    if (sr.name() != null && sr.name().equals(dbr.scenarioName())) {
                        dbDiffs += dbr.differences() == null ? 0 : dbr.differences().size();
                    }
                }
            }
            cases.append("  <testcase classname=\"twincheck.scenario\" name=\"").append(esc(sr.name() == null ? "scenario" : sr.name())).append("\"");
            if (httpDiffs + dbDiffs > 0) {
                failures++;
                cases.append(">\n    <failure message=\"").append(esc((httpDiffs + dbDiffs) + " difference(s) detected"))
                        .append("\">").append(esc("httpDifferences=" + httpDiffs + ", dbDifferences=" + dbDiffs)).append("</failure>\n  </testcase>\n");
            } else {
                cases.append("/>\n");
            }
        }

        // Migration case
        if (report.isMigrationAware() || report.getMigrationExecution() != null || report.getFinalAssessment() != null) {
            tests++;
            String mig = report.getFinalAssessment() != null ? report.getFinalAssessment().getMigrationExecution() : null;
            String overall = report.getFinalAssessment() != null ? report.getFinalAssessment().getOverallUpgradeVerdict() : null;
            boolean migFail = "FAIL".equalsIgnoreCase(mig) || "UNSAFE".equalsIgnoreCase(overall)
                    || (report.getMigrationExecution() != null && !report.getMigrationExecution().isSuccess());
            cases.append("  <testcase classname=\"twincheck.migration\" name=\"migration-aware\">");
            if (migFail) {
                failures++;
                String msg = report.getMigrationExecution() != null && report.getMigrationExecution().getError() != null
                        ? report.getMigrationExecution().getError() : "Migration/upgrade verdict unsafe or failed";
                cases.append("\n    <failure message=\"").append(esc(msg)).append("\">")
                        .append(esc(jsonSafe(report.getFinalAssessment()))).append("</failure>\n  </testcase>\n");
            } else if ("NOT_RUN".equalsIgnoreCase(mig)) {
                cases.append("\n    <skipped message=\"Not run\"/>\n  </testcase>\n");
            } else {
                cases.append("</testcase>\n");
            }
        }

        // Operational case
        if (report.getOperationalResilience() != null && report.getOperationalResilience().isEnabled()) {
            tests++;
            String v = report.getOperationalResilience().getVerdict() == null ? "UNAVAILABLE" : report.getOperationalResilience().getVerdict().name();
            cases.append("  <testcase classname=\"twincheck.operational\" name=\"operational-resilience\">");
            if ("FAIL".equalsIgnoreCase(v)) {
                failures++;
                cases.append("\n    <failure message=\"").append(esc(report.getOperationalResilience().getVerdictReason() == null ? "Operational FAIL" : report.getOperationalResilience().getVerdictReason()))
                        .append("\"/>\n  </testcase>\n");
            } else if ("INCONCLUSIVE".equalsIgnoreCase(v) || "UNAVAILABLE".equalsIgnoreCase(v)) {
                cases.append("\n    <skipped message=\"").append(esc(v + ": " + (report.getOperationalResilience().getVerdictReason() == null ? "" : report.getOperationalResilience().getVerdictReason()))).append("\"/>\n  </testcase>\n");
            } else {
                cases.append("</testcase>\n");
            }
        }

        // State compat case
        if (report.getStateCompatibility() != null && report.getStateCompatibility().isEnabled()) {
            tests++;
            long fail = report.getStateCompatibility().getEntries() == null ? 0 : report.getStateCompatibility().getEntries().stream().filter(e -> "FAIL".equalsIgnoreCase(String.valueOf(e.getVerdict()))).count();
            long inconc = report.getStateCompatibility().getEntries() == null ? 0 : report.getStateCompatibility().getEntries().stream().filter(e -> "INCONCLUSIVE".equalsIgnoreCase(String.valueOf(e.getVerdict()))).count();
            cases.append("  <testcase classname=\"twincheck.state-compat\" name=\"state-compatibility\">");
            if (fail > 0) {
                failures++;
                cases.append("\n    <failure message=\"").append(esc(fail + " state compatibility failure(s)")).append("\"/>\n  </testcase>\n");
            } else if (inconc > 0) {
                cases.append("\n    <skipped message=\"").append(esc(inconc + " inconclusive state compatibility entry(ies)")).append("\"/>\n  </testcase>\n");
            } else {
                cases.append("</testcase>\n");
            }
        }

        xml.append("<testsuites>\n  <testsuite name=\"twincheck\" tests=\"").append(tests)
                .append("\" failures=\"").append(failures).append("\" errors=\"").append(errors).append("\">\n");
        xml.append(cases);
        xml.append("  </testsuite>\n</testsuites>\n");
        return xml.toString();
    }

    private com.fasterxml.jackson.databind.JsonNode sarif(RunReport report) {
        com.fasterxml.jackson.databind.node.ObjectNode root = mapper.createObjectNode();
        root.put("$schema", "https://json.schemastore.org/sarif-2.1.0.json");
        root.put("version", "2.1.0");
        com.fasterxml.jackson.databind.node.ArrayNode runs = root.putArray("runs");
        com.fasterxml.jackson.databind.node.ObjectNode run = runs.addObject();
        com.fasterxml.jackson.databind.node.ObjectNode tool = run.putObject("tool");
        com.fasterxml.jackson.databind.node.ObjectNode driver = tool.putObject("driver");
        driver.put("name", "TwinCheck");
        driver.put("informationUri", "https://github.com/TwinCheck/TwinCheck");
        driver.put("version", "0.1.0");
        com.fasterxml.jackson.databind.node.ArrayNode rules = driver.putArray("rules");
        addSarifRule(rules, "twincheck/http-diff", "HTTP difference", "Detected HTTP response difference between old and new versions.");
        addSarifRule(rules, "twincheck/db-diff", "Database difference", "Detected database end-state difference between old and new versions.");
        addSarifRule(rules, "twincheck/migration-fail", "Migration failure", "Migration-aware verification failed or upgrade marked UNSAFE.");
        addSarifRule(rules, "twincheck/operational-fail", "Operational regression", "Operational resilience analysis reported FAIL.");
        addSarifRule(rules, "twincheck/state-compat-fail", "State compatibility failure", "Cross-version state compatibility check failed.");

        com.fasterxml.jackson.databind.node.ArrayNode results = run.putArray("results");
        for (Difference d : report.getDifferences() == null ? List.<Difference>of() : report.getDifferences()) {
            addSarifResult(results, "twincheck/http-diff", "error",
                    "HTTP difference in " + safe(d.scenario()) + " / " + safe(d.step()) + ": " + safe(d.detail()),
                    safe(d.path()), safe(d.oldValue()), safe(d.newValue()));
        }
        if (report.getDatabaseResults() != null) {
            for (ScenarioDatabaseResult dbr : report.getDatabaseResults()) {
                for (DbDifference d : dbr.differences() == null ? List.<DbDifference>of() : dbr.differences()) {
                    addSarifResult(results, "twincheck/db-diff", "error",
                            "DB difference in " + safe(d.scenario()) + " table " + safe(d.table()) + " pk " + safe(d.primaryKey()) + ": " + safe(d.detail()),
                            safe(d.table()) + "." + safe(d.column()), safe(d.oldValue()), safe(d.newValue()));
                }
            }
        }
        if (report.getFinalAssessment() != null && ("FAIL".equalsIgnoreCase(report.getFinalAssessment().getMigrationExecution())
                || "UNSAFE".equalsIgnoreCase(report.getFinalAssessment().getOverallUpgradeVerdict()))) {
            addSarifResult(results, "twincheck/migration-fail", "error",
                    "Migration/upgrade unsafe: " + safe(report.getFinalAssessment().getSummary()),
                    "migration", safe(report.getFinalAssessment().getMigrationExecution()), safe(report.getFinalAssessment().getOverallUpgradeVerdict()));
        }
        if (report.getOperationalResilience() != null && report.getOperationalResilience().isEnabled()
                && report.getOperationalResilience().getVerdict() != null
                && "FAIL".equalsIgnoreCase(report.getOperationalResilience().getVerdict().name())) {
            addSarifResult(results, "twincheck/operational-fail", "error",
                    "Operational resilience FAIL: " + safe(report.getOperationalResilience().getVerdictReason()),
                    "operational", "", "");
        }
        if (report.getStateCompatibility() != null && report.getStateCompatibility().getEntries() != null) {
            for (var e : report.getStateCompatibility().getEntries()) {
                if ("FAIL".equalsIgnoreCase(String.valueOf(e.getVerdict()))) {
                    addSarifResult(results, "twincheck/state-compat-fail", "error",
                            "State compatibility FAIL: " + safe(e.getScenario()) + " " + safe(e.getDetail()),
                            "state-compat/" + safe(e.getScenario()), "", "");
                }
            }
        }

        com.fasterxml.jackson.databind.node.ArrayNode invocations = run.putArray("invocations");
        com.fasterxml.jackson.databind.node.ObjectNode inv = invocations.addObject();
        inv.put("executionSuccessful", true);
        inv.put("endTimeUtc", report.getFinishedAt() == null ? "" : report.getFinishedAt());
        return root;
    }

    private void addSarifRule(com.fasterxml.jackson.databind.node.ArrayNode rules, String id, String name, String desc) {
        com.fasterxml.jackson.databind.node.ObjectNode r = rules.addObject();
        r.put("id", id);
        r.put("name", name);
        com.fasterxml.jackson.databind.node.ObjectNode shortDesc = r.putObject("shortDescription");
        shortDesc.put("text", desc);
    }

    private void addSarifResult(com.fasterxml.jackson.databind.node.ArrayNode results, String ruleId, String level,
                                String message, String location, String oldValue, String newValue) {
        com.fasterxml.jackson.databind.node.ObjectNode r = results.addObject();
        r.put("ruleId", ruleId);
        r.put("level", level);
        r.putObject("message").put("text", message);
        com.fasterxml.jackson.databind.node.ArrayNode locs = r.putArray("locations");
        com.fasterxml.jackson.databind.node.ObjectNode loc = locs.addObject();
        loc.putObject("physicalLocation").putObject("artifactLocation").put("uri", location == null || location.isBlank() ? "twincheck-report" : location);
        com.fasterxml.jackson.databind.node.ObjectNode props = r.putObject("properties");
        if (oldValue != null && !oldValue.isBlank()) props.put("oldValue", oldValue);
        if (newValue != null && !newValue.isBlank()) props.put("newValue", newValue);
    }

    private String jsonSafe(Object o) {
        try { return mapper.writeValueAsString(o); } catch (Exception e) { return String.valueOf(o); }
    }

    private String esc(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
