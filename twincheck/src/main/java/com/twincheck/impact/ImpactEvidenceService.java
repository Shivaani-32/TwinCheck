package com.twincheck.impact;

import com.twincheck.compare.Difference;
import com.twincheck.config.RunnerConfig;
import com.twincheck.dbstate.DbDifference;
import com.twincheck.invariant.InvariantEvaluation;
import com.twincheck.preservation.PreservationFinding;
import com.twincheck.preservation.PreservationResult;
import com.twincheck.report.RunReport;
import com.twincheck.report.RunRequest;
import com.twincheck.schema.SchemaDifference;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public final class ImpactEvidenceService {
    private final ChangeInventoryBuilder inventoryBuilder;

    public ImpactEvidenceService(ChangeInventoryBuilder inventoryBuilder) {
        this.inventoryBuilder = inventoryBuilder;
    }

    public ImpactEvidencePack analyze(RunRequest request, RunReport report) {
        RunnerConfig config = request.config();
        Path oldDir = request.oldApp().directory();
        Path newDir = request.newApp().directory();
        ChangeInventory inventory = inventoryBuilder.build(oldDir, newDir, config);

        List<RegressionCorrelation> correlations = new ArrayList<>();
        correlations.addAll(correlateHttpDifferences(report, inventory));
        correlations.addAll(correlateDbDifferences(report, inventory));
        correlations.addAll(correlateInvariantViolations(report, inventory));
        correlations.addAll(correlatePreservationFindings(report, inventory));
        correlations.addAll(correlateSchemaDifferences(report, inventory));

        // Deduplicate by regression+change set keeping strongest classification
        correlations = dedupe(correlations);
        assignIds(correlations);

        ImpactEvidencePack pack = new ImpactEvidencePack();
        pack.setEnabled(true);
        pack.setChangeInventory(inventory);
        pack.setCorrelations(correlations);
        pack.setImpactAnalysis(ImpactAnalysis.fromCorrelations(correlations));
        pack.setLimitations(buildLimitations(report, inventory, correlations));
        return pack;
    }

    private List<RegressionCorrelation> correlateHttpDifferences(RunReport report, ChangeInventory inventory) {
        List<RegressionCorrelation> out = new ArrayList<>();
        for (Difference d : safe(report.getDifferences())) {
            RegressionCorrelation.RegressionRef ref = new RegressionCorrelation.RegressionRef(
                    "HTTP_DIFFERENCE", d.id(), d.scenario(), d.category(), d.detail(), d.path(), d.oldValue(), d.newValue());
            List<ChangeItem> matches = new ArrayList<>();
            List<String> evidence = new ArrayList<>();
            String classification = RegressionCorrelation.INCONCLUSIVE;
            String uncertainty = "Automatic correlation is heuristic; verify with the referenced change and response evidence.";

            if ("DATE_SERIALIZATION".equals(d.category())) {
                matches.addAll(findDateChanges(d, inventory, evidence));
                classification = classifyDate(matches, d, evidence);
                if (matches.isEmpty()) uncertainty = "No date/serialization-related change was found in the compared artifacts; the difference may come from runtime behavior, dependencies, or unscanned files.";
            } else if ("NUMERIC_VALUE".equals(d.category()) || "NUMERIC_SCALE".equals(d.category())
                    || ("JSON_VALUE".equals(d.category()) && looksNumeric(d.oldValue(), d.newValue()))) {
                matches.addAll(findNumericChanges(d, inventory, evidence));
                classification = classifyNumeric(matches, evidence);
            } else if ("CONCURRENT_DISTRIBUTION".equals(d.category())) {
                matches.addAll(findConcurrencyChanges(d, inventory, evidence));
                classification = matches.isEmpty() ? RegressionCorrelation.INCONCLUSIVE : RegressionCorrelation.POSSIBLE_CORRELATION;
                if (matches.isEmpty()) uncertainty = "Concurrent distribution differences were observed, but no lock/transaction/concurrency-related source change was matched automatically.";
            } else {
                matches.addAll(findGenericChanges(d, inventory, evidence));
                classification = matches.isEmpty() ? RegressionCorrelation.INCONCLUSIVE : RegressionCorrelation.POSSIBLE_CORRELATION;
            }

            if (matches.isEmpty()) {
                // per requirement "Every correlation must reference an actual regression and an actual change" - so don't emit a correlation with no changes.
                // But we should still be transparent? We can emit INCONCLUSIVE with no change refs? No, that would violate. Skip.
                continue;
            }
            RegressionCorrelation c = buildCorrelation(ref, matches, classification,
                    rationaleForHttp(d, classification), evidence, uncertainty, report, d.scenario(), null, null, null);
            c.getImpacted().setEndpoints(findEndpoints(report, d.scenario(), d.step()));
            out.add(c);
        }
        return out;
    }

    private List<ChangeItem> findDateChanges(Difference d, ChangeInventory inv, List<String> evidence) {
        List<ChangeItem> matches = new ArrayList<>();
        for (ChangeItem c : inv.allChanges()) {
            String hay = haystack(c);
            boolean hasDateKeyword = containsAny(hay, "dateformat", "timestamp_pattern", "jsonformat",
                    "spring.jackson.date-format", "datetimeformat", "localdatetime", "yyyy", "iso-8601", "iso8601");
            boolean hasValue = containsValue(c, d.oldValue()) || containsValue(c, d.newValue());
            boolean hasPathHint = !isBlank(d.path()) && hay.toLowerCase(Locale.ROOT).contains(lastPathSegment(d.path()).toLowerCase(Locale.ROOT));
            if (hasValue) {
                matches.add(c);
                evidence.add("Change " + c.id() + " contains date value evidence related to " + d.oldValue() + " -> " + d.newValue());
            } else if (hasDateKeyword && (hasPathHint || "DATE_SERIALIZATION".equals(d.category()))) {
                matches.add(c);
                evidence.add("Change " + c.id() + " modifies date/serialization-related code or configuration (" + c.path() + ")");
            }
        }
        return distinctChanges(matches);
    }

    private String classifyDate(List<ChangeItem> matches, Difference d, List<String> evidence) {
        if (matches.isEmpty()) return RegressionCorrelation.INCONCLUSIVE;
        boolean literalBothSides = matches.stream().anyMatch(c -> containsValue(c, d.oldValue()) && containsValue(c, d.newValue()));
        if (literalBothSides) return RegressionCorrelation.DIRECT_EVIDENCE;
        boolean literalOneSide = matches.stream().anyMatch(c -> containsValue(c, d.oldValue()) || containsValue(c, d.newValue()));
        if (literalOneSide) return RegressionCorrelation.STRONG_CORRELATION;
        return RegressionCorrelation.STRONG_CORRELATION;
    }

    private List<ChangeItem> findNumericChanges(Difference d, ChangeInventory inv, List<String> evidence) {
        List<ChangeItem> matches = new ArrayList<>();
        String col = lastPathSegment(d.path());
        for (ChangeItem c : inv.allChanges()) {
            String hay = haystack(c);
            boolean numericKeyword = containsAny(hay, "bigdecimal", "setscale", "roundingmode", "precision", "scale", "numeric", "decimal", "persist");
            boolean hasValue = containsValue(c, d.oldValue()) || containsValue(c, d.newValue());
            boolean hasCol = !isBlank(col) && hay.toLowerCase(Locale.ROOT).contains(col.toLowerCase(Locale.ROOT));
            boolean numericCategory = "DB_NUMERIC_VALUE".equals(d.category()) || "DB_NUMERIC_SCALE".equals(d.category())
                    || "NUMERIC_VALUE".equals(d.category()) || "NUMERIC_SCALE".equals(d.category())
                    || "JSON_VALUE".equals(d.category());
            if (hasValue || (numericKeyword && (hasCol || numericCategory))) {
                matches.add(c);
                if (hasValue) evidence.add("Change " + c.id() + " contains numeric value evidence " + d.oldValue() + " -> " + d.newValue());
                else evidence.add("Change " + c.id() + " modifies numeric/scale/precision handling in " + c.path());
            }
        }
        return distinctChanges(matches);
    }

    private String classifyNumeric(List<ChangeItem> matches, List<String> evidence) {
        if (matches.isEmpty()) return RegressionCorrelation.INCONCLUSIVE;
        boolean hasSource = matches.stream().anyMatch(c -> "SOURCE_FILE".equals(c.kind()) || "MIGRATION_SCRIPT".equals(c.kind()));
        boolean hasValueEvidence = evidence.stream().anyMatch(e -> e.contains("numeric value evidence"));
        if (hasValueEvidence && hasSource) return RegressionCorrelation.DIRECT_EVIDENCE;
        if (hasSource) return RegressionCorrelation.STRONG_CORRELATION;
        return RegressionCorrelation.POSSIBLE_CORRELATION;
    }

    private List<ChangeItem> findConcurrencyChanges(Difference d, ChangeInventory inv, List<String> evidence) {
        List<ChangeItem> matches = new ArrayList<>();
        for (ChangeItem c : inv.allChanges()) {
            String hay = haystack(c);
            if (containsAny(hay, "for update", "pessimistic", "optimistic", "lock", "synchronized", "@version",
                    "isolation", "concurrent", "transactional", "retry")) {
                matches.add(c);
                evidence.add("Change " + c.id() + " contains concurrency/locking/transaction-related evidence in " + c.path());
            }
        }
        return distinctChanges(matches);
    }

    private List<ChangeItem> findGenericChanges(Difference d, ChangeInventory inv, List<String> evidence) {
        List<ChangeItem> matches = new ArrayList<>();
        String segment = lastPathSegment(d.path());
        for (ChangeItem c : inv.allChanges()) {
            String hay = haystack(c);
            boolean hasValue = containsValue(c, d.oldValue()) || containsValue(c, d.newValue());
            boolean hasSegment = !isBlank(segment) && segment.length() > 2 && hay.toLowerCase(Locale.ROOT).contains(segment.toLowerCase(Locale.ROOT));
            if (hasValue || hasSegment) {
                matches.add(c);
                evidence.add("Change " + c.id() + " matched regression evidence by " + (hasValue ? "value" : "path segment '" + segment + "'"));
            }
        }
        return distinctChanges(matches);
    }

    private List<RegressionCorrelation> correlateDbDifferences(RunReport report, ChangeInventory inventory) {
        List<RegressionCorrelation> out = new ArrayList<>();
        for (DbDifference d : safe(report.getDatabaseResults()).stream().flatMap(r -> safe(r.differences()).stream()).toList()) {
            RegressionCorrelation.RegressionRef ref = new RegressionCorrelation.RegressionRef(
                    "DB_DIFFERENCE", d.id(), d.scenario(), d.category(), d.detail(),
                    d.table() + "/" + d.primaryKey() + "/" + d.column(), d.oldValue(), d.newValue());
            List<ChangeItem> matches = new ArrayList<>();
            List<String> evidence = new ArrayList<>();
            String classification = RegressionCorrelation.INCONCLUSIVE;
            String uncertainty = "Database end-state differences can be caused by application logic, schema, or migration changes; verify with the referenced evidence.";

            if ("DB_NUMERIC_VALUE".equals(d.category()) || "DB_NUMERIC_SCALE".equals(d.category())) {
                matches.addAll(findDbNumericChanges(d, inventory, evidence));
                classification = classifyNumeric(matches, evidence);
            } else if ("ROW_MISSING".equals(d.category()) || "ROW_INSERTED".equals(d.category()) || "ROW_DELETED".equals(d.category())) {
                matches.addAll(findRowChanges(d, inventory, evidence));
                classification = matches.isEmpty() ? RegressionCorrelation.INCONCLUSIVE
                        : (evidence.stream().anyMatch(e -> e.contains("migration")) ? RegressionCorrelation.STRONG_CORRELATION : RegressionCorrelation.POSSIBLE_CORRELATION);
            } else if ("DB_VALUE".equals(d.category()) || "NULLABILITY".equals(d.category())) {
                matches.addAll(findDbValueChanges(d, inventory, evidence));
                classification = matches.isEmpty() ? RegressionCorrelation.INCONCLUSIVE : RegressionCorrelation.POSSIBLE_CORRELATION;
            } else {
                matches.addAll(findDbValueChanges(d, inventory, evidence));
                classification = matches.isEmpty() ? RegressionCorrelation.INCONCLUSIVE : RegressionCorrelation.POSSIBLE_CORRELATION;
            }

            if (matches.isEmpty()) continue;
            RegressionCorrelation c = buildCorrelation(ref, matches, classification,
                    "DB difference " + d.category() + " on " + d.table() + "." + d.column() + " correlates to detected change(s) by evidence; correlation does not prove causation.",
                    evidence, uncertainty, report, d.scenario(), d.table(), d.column(), null);
            out.add(c);
        }
        return out;
    }

    private List<ChangeItem> findDbNumericChanges(DbDifference d, ChangeInventory inv, List<String> evidence) {
        List<ChangeItem> matches = new ArrayList<>();
        for (ChangeItem c : inv.allChanges()) {
            String hay = haystack(c);
            boolean numeric = containsAny(hay, "bigdecimal", "setscale", "roundingmode", "numeric(", "decimal(", "precision", "scale");
            boolean hasTable = hay.toLowerCase(Locale.ROOT).contains(d.table().toLowerCase(Locale.ROOT));
            boolean hasCol = !isBlank(d.column()) && hay.toLowerCase(Locale.ROOT).contains(d.column().toLowerCase(Locale.ROOT));
            boolean hasVal = containsValue(c, d.oldValue()) || containsValue(c, d.newValue());
            if (hasVal || (numeric && (hasTable || hasCol || "SOURCE_FILE".equals(c.kind())))) {
                matches.add(c);
                evidence.add("Change " + c.id() + " matches numeric DB difference on " + d.table() + "." + d.column()
                        + (hasVal ? " by value evidence" : " by numeric/precision-related source or schema change"));
            }
        }
        return distinctChanges(matches);
    }

    private List<ChangeItem> findRowChanges(DbDifference d, ChangeInventory inv, List<String> evidence) {
        List<ChangeItem> matches = new ArrayList<>();
        for (ChangeItem c : inv.allChanges()) {
            String hay = haystack(c);
            boolean hasTable = hay.toLowerCase(Locale.ROOT).contains(d.table().toLowerCase(Locale.ROOT));
            boolean tx = containsAny(hay, "transaction", "commit", "rollback", "executewithoutresult", "transfer", "delete", "insert");
            boolean migration = "MIGRATION_SCRIPT".equals(c.kind());
            if ((migration && hasTable) || (tx && hasTable) || (tx && "SOURCE_FILE".equals(c.kind()))) {
                matches.add(c);
                evidence.add("Change " + c.id() + " may relate to row presence change in " + d.table() + " (" + c.path() + ")");
            }
        }
        return distinctChanges(matches);
    }

    private List<ChangeItem> findDbValueChanges(DbDifference d, ChangeInventory inv, List<String> evidence) {
        List<ChangeItem> matches = new ArrayList<>();
        for (ChangeItem c : inv.allChanges()) {
            String hay = haystack(c);
            boolean hasTable = hay.toLowerCase(Locale.ROOT).contains(d.table().toLowerCase(Locale.ROOT));
            boolean hasCol = !isBlank(d.column()) && !"-".equals(d.column()) && hay.toLowerCase(Locale.ROOT).contains(d.column().toLowerCase(Locale.ROOT));
            boolean hasVal = containsValue(c, d.oldValue()) || containsValue(c, d.newValue());
            if (hasVal || (hasTable && hasCol)) {
                matches.add(c);
                evidence.add("Change " + c.id() + " references " + d.table() + "." + d.column() + " or matching value evidence");
            }
        }
        return distinctChanges(matches);
    }

    private List<RegressionCorrelation> correlateInvariantViolations(RunReport report, ChangeInventory inventory) {
        List<RegressionCorrelation> out = new ArrayList<>();
        for (InvariantEvaluation inv : safe(report.getInvariantResults())) {
            if (!"INVARIANT_VIOLATION".equals(inv.getClassification()) && !"BEHAVIOURAL_DIFFERENCE".equals(inv.getClassification())) {
                continue;
            }
            String detail = inv.getDetail() == null ? "" : inv.getDetail();
            RegressionCorrelation.RegressionRef ref = new RegressionCorrelation.RegressionRef(
                    "INVARIANT", inv.getName(), extractScenarioFromDetail(detail), inv.getClassification(),
                    detail, inv.getName(), null, null);
            List<ChangeItem> matches = new ArrayList<>();
            List<String> evidence = new ArrayList<>();
            for (ChangeItem c : inventory.allChanges()) {
                String hay = haystack(c);
                boolean mentionsInvariant = !isBlank(inv.getName()) && hay.toLowerCase(Locale.ROOT).contains(inv.getName().toLowerCase(Locale.ROOT));
                boolean mentionsTable = containsAnyTable(hay, report);
                if (mentionsInvariant || (mentionsTable && ("MIGRATION_SCRIPT".equals(c.kind()) || "SOURCE_FILE".equals(c.kind())))) {
                    // be conservative: require some table/field overlap from invariant sql or detail
                    if (mentionsInvariant || invariantTouchesChange(inv, c)) {
                        matches.add(c);
                        evidence.add("Change " + c.id() + " is related to invariant " + inv.getName() + " by " + (mentionsInvariant ? "name reference" : "table/column evidence"));
                    }
                }
            }
            if (matches.isEmpty()) continue;
            RegressionCorrelation c = buildCorrelation(ref, distinctChanges(matches), RegressionCorrelation.POSSIBLE_CORRELATION,
                    "Invariant " + inv.getClassification() + " may be related to detected change(s); invariant evidence is independent and does not prove causation.",
                    evidence, "Invariant correlation is heuristic; review the invariant SQL, violating rows, and referenced changes.", report,
                    extractScenarioFromDetail(detail), null, null, inv.getName());
            out.add(c);
        }
        return out;
    }

    private List<RegressionCorrelation> correlatePreservationFindings(RunReport report, ChangeInventory inventory) {
        List<RegressionCorrelation> out = new ArrayList<>();
        PreservationResult pres = report.getDataPreservation();
        if (pres == null || pres.getContracts() == null) return out;
        for (PreservationResult.ContractResult contract : pres.getContracts()) {
            for (PreservationFinding f : safe(contract.getFindings())) {
                String id = "PRESERVATION/" + f.contractTable() + "/" + f.primaryKey() + "/" + f.field() + "/" + f.category();
                RegressionCorrelation.RegressionRef ref = new RegressionCorrelation.RegressionRef(
                        "PRESERVATION_FINDING", id, null, f.category(), f.detail(),
                        f.contractTable() + "/" + f.primaryKey() + "/" + f.field(), f.expectedValue(), f.observedValue());
                List<ChangeItem> matches = new ArrayList<>();
                List<String> evidence = new ArrayList<>();
                for (ChangeItem c : inventory.allChanges()) {
                    String hay = haystack(c).toLowerCase(Locale.ROOT);
                    boolean table = hay.contains(f.contractTable().toLowerCase(Locale.ROOT));
                    boolean field = !isBlank(f.field()) && !"-".equals(f.field()) && hay.contains(f.field().toLowerCase(Locale.ROOT));
                    boolean migration = "MIGRATION_SCRIPT".equals(c.kind());
                    if ((migration && table) || (table && field)) {
                        matches.add(c);
                        evidence.add("Change " + c.id() + " references preserved table/field " + f.contractTable() + "." + f.field());
                    }
                }
                if (matches.isEmpty()) continue;
                String classification = matches.stream().anyMatch(c -> "MIGRATION_SCRIPT".equals(c.kind()))
                        ? RegressionCorrelation.STRONG_CORRELATION : RegressionCorrelation.POSSIBLE_CORRELATION;
                RegressionCorrelation c = buildCorrelation(ref, distinctChanges(matches), classification,
                        "Data preservation finding " + f.category() + " on " + f.contractTable() + " correlates to migration/change evidence; review migration intent and contract.",
                        evidence, "Preservation contracts detect data loss/mismatch; correlation indicates a plausible related change, not proof of intent or sole cause.",
                        report, null, f.contractTable(), "-".equals(f.field()) ? null : f.field(), null);
                out.add(c);
            }
        }
        return out;
    }

    private List<RegressionCorrelation> correlateSchemaDifferences(RunReport report, ChangeInventory inventory) {
        List<RegressionCorrelation> out = new ArrayList<>();
        if (report.getSchemaEvolution() == null || report.getSchemaEvolution().getDifferences() == null) return out;
        for (SchemaDifference d : report.getSchemaEvolution().getDifferences()) {
            if ("INFORMATIONAL".equals(d.classification())) continue; // not a regression/finding requiring correlation in same way
            String id = "SCHEMA/" + d.table() + "/" + d.category() + "/" + (d.object() == null ? "" : d.object().replace(' ', '_'));
            RegressionCorrelation.RegressionRef ref = new RegressionCorrelation.RegressionRef(
                    "SCHEMA_DIFFERENCE", id, null, d.category(), d.detail(), d.object(), d.oldValue(), d.newValue());
            List<ChangeItem> matches = new ArrayList<>();
            List<String> evidence = new ArrayList<>();
            for (ChangeItem c : inventory.allChanges()) {
                String hay = haystack(c).toLowerCase(Locale.ROOT);
                boolean table = !isBlank(d.table()) && hay.contains(d.table().toLowerCase(Locale.ROOT));
                boolean obj = !isBlank(d.object()) && hay.contains(d.object().toLowerCase(Locale.ROOT));
                boolean migration = "MIGRATION_SCRIPT".equals(c.kind());
                boolean schemaKeyword = containsAny(hay, "alter table", "drop", "rename", "add column", "type", "numeric", "decimal");
                if ((migration && (table || obj || schemaKeyword)) || (table && obj)) {
                    matches.add(c);
                    evidence.add("Change " + c.id() + " contains schema/migration evidence for " + d.table() + " " + d.object());
                }
            }
            if (matches.isEmpty()) continue;
            String classification = matches.stream().anyMatch(c -> "MIGRATION_SCRIPT".equals(c.kind()))
                    ? RegressionCorrelation.DIRECT_EVIDENCE : RegressionCorrelation.STRONG_CORRELATION;
            String uncertainty = "Schema differences are observed from metadata comparison; migration script correlation is evidence-based but does not by itself prove runtime safety.";
            RegressionCorrelation c = buildCorrelation(ref, distinctChanges(matches), classification,
                    "Schema difference " + d.category() + " is correlated to detected migration/schema change evidence.",
                    evidence, uncertainty, report, null, d.table(), extractColumnFromObject(d.object()), null);
            out.add(c);
        }
        return out;
    }

    private RegressionCorrelation buildCorrelation(RegressionCorrelation.RegressionRef ref, List<ChangeItem> matches,
                                                   String classification, String rationale, List<String> evidence,
                                                   String uncertainty, RunReport report, String scenario,
                                                   String table, String column, String invariant) {
        RegressionCorrelation c = new RegressionCorrelation();
        c.setRegression(ref);
        c.setClassification(classification);
        c.setRationale(rationale);
        c.setSupportingEvidence(new ArrayList<>(new LinkedHashSet<>(evidence)));
        c.setUncertainty(uncertainty);
        c.setChanges(matches.stream().map(m -> new RegressionCorrelation.ChangeRef(
                m.id(), m.kind(), m.changeType(), m.path(), m.detail())).toList());
        RegressionCorrelation.ImpactedArea impacted = c.getImpacted();
        if (!isBlank(scenario)) impacted.getScenarios().add(scenario);
        if (!isBlank(ref.scenario()) && !impacted.getScenarios().contains(ref.scenario())) impacted.getScenarios().add(ref.scenario());
        if (!isBlank(table)) impacted.getTables().add(table);
        if (!isBlank(column)) impacted.getColumns().add((isBlank(table) ? "" : table + ".") + column);
        if (!isBlank(invariant)) impacted.getInvariants().add(invariant);
        for (ChangeItem m : matches) {
            impacted.getComponents().add(m.kind() + ":" + m.path());
        }
        // derive endpoints/tables/columns from report evidence where possible
        impacted.setEndpoints(distinctStrings(impacted.getEndpoints()));
        impacted.setTables(distinctStrings(impacted.getTables()));
        impacted.setColumns(distinctStrings(impacted.getColumns()));
        impacted.setInvariants(distinctStrings(impacted.getInvariants()));
        impacted.setScenarios(distinctStrings(impacted.getScenarios()));
        impacted.setComponents(distinctStrings(impacted.getComponents()));
        return c;
    }

    private String rationaleForHttp(Difference d, String classification) {
        return "HTTP " + d.category() + " difference at " + d.path()
                + " was correlated to detected change(s) using " + classification
                + ". Correlation references actual report evidence and actual change inventory items; it does not prove causation.";
    }

    private List<String> findEndpoints(RunReport report, String scenarioName, String stepName) {
        if (report.getScenarios() == null) return List.of();
        return report.getScenarios().stream()
                .filter(s -> Objects.equals(s.name(), scenarioName))
                .flatMap(s -> s.steps().stream())
                .filter(st -> isBlank(stepName) || Objects.equals(st.name(), stepName))
                .map(st -> st.oldExchange().method() + " " + st.oldExchange().path())
                .distinct()
                .toList();
    }

    private String extractScenarioFromDetail(String detail) {
        if (isBlank(detail)) return null;
        int start = detail.indexOf('[');
        int end = detail.indexOf(']');
        if (start >= 0 && end > start + 1) return detail.substring(start + 1, end);
        return null;
    }

    private boolean containsAnyTable(String hayLower, RunReport report) {
        if (report.getDatabaseResults() == null) return false;
        return report.getDatabaseResults().stream()
                .filter(r -> r.oldSnapshot() != null)
                .flatMap(r -> r.oldSnapshot().stream())
                .map(t -> t.table().toLowerCase(Locale.ROOT))
                .distinct()
                .anyMatch(hayLower::contains);
    }

    private boolean invariantTouchesChange(InvariantEvaluation inv, ChangeItem c) {
        String hay = (haystack(c) + " " + safeStr(inv.getSql()) + " " + safeStr(inv.getDetail())).toLowerCase(Locale.ROOT);
        // require a table-like token from SQL to appear in change
        String sql = safeStr(inv.getSql()).toLowerCase(Locale.ROOT);
        List<String> tokens = List.of(sql.split("[^a-zA-Z0-9_]+"));
        String changeHay = haystack(c).toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (token.length() < 4) continue;
            if (List.of("select","from","where","join","group","having","count","sum","case","when","then","else","end","true","false","null","and","not","exists").contains(token)) continue;
            if (changeHay.contains(token)) return true;
        }
        return false;
    }

    private String extractColumnFromObject(String object) {
        if (isBlank(object)) return null;
        int dot = object.lastIndexOf('.');
        String col = dot >= 0 ? object.substring(dot + 1) : object;
        if (col.contains("->")) col = col.substring(col.indexOf("->") + 2).trim();
        return col;
    }

    private void assignIds(List<RegressionCorrelation> correlations) {
        int i = 1;
        for (RegressionCorrelation c : correlations) c.setId("CORR-" + i++);
    }

    private List<RegressionCorrelation> dedupe(List<RegressionCorrelation> correlations) {
        Map<String, RegressionCorrelation> byKey = new LinkedHashMap<>();
        for (RegressionCorrelation c : correlations) {
            String key = c.getRegression().source() + "|" + c.getRegression().id() + "|" +
                    c.getChanges().stream().map(RegressionCorrelation.ChangeRef::changeId).sorted().collect(Collectors.joining(","));
            RegressionCorrelation existing = byKey.get(key);
            if (existing == null || rank(c.getClassification()) > rank(existing.getClassification())) {
                byKey.put(key, c);
            } else if (existing != null) {
                // merge evidence
                LinkedHashSet<String> ev = new LinkedHashSet<>(existing.getSupportingEvidence());
                ev.addAll(c.getSupportingEvidence());
                existing.setSupportingEvidence(new ArrayList<>(ev));
            }
        }
        return new ArrayList<>(byKey.values());
    }

    private int rank(String classification) {
        return switch (classification == null ? "" : classification) {
            case "DIRECT_EVIDENCE" -> 4;
            case "STRONG_CORRELATION" -> 3;
            case "POSSIBLE_CORRELATION" -> 2;
            case "INCONCLUSIVE" -> 1;
            default -> 0;
        };
    }

    private List<String> buildLimitations(RunReport report, ChangeInventory inventory, List<RegressionCorrelation> correlations) {
        List<String> l = new ArrayList<>();
        l.add("Impact evidence correlation is deterministic and evidence-based; it does not prove causation.");
        l.add("Change inventory compares available project artifacts (pom, config, source, configured migration scripts) and may not include external infrastructure, runtime flags, or undeclared changes.");
        if (inventory.allChanges().isEmpty()) l.add("No file-level changes were detected between compared sources; correlations may be unavailable.");
        if (correlations.stream().anyMatch(c -> RegressionCorrelation.INCONCLUSIVE.equals(c.getClassification()))) {
            l.add("Some correlations are INCONCLUSIVE because evidence was insufficient to link a detected regression to a specific change.");
        }
        if (report.getDifferences().isEmpty() && report.getDatabaseResults().stream().allMatch(r -> r.differences().isEmpty())
                && safe(report.getInvariantResults()).stream().noneMatch(i -> "INVARIANT_VIOLATION".equals(i.getClassification()) || "BEHAVIOURAL_DIFFERENCE".equals(i.getClassification()))) {
            l.add("No regressions were detected in Phase 1-4 findings; impact analysis reports change inventory without regression correlations.");
        }
        return l;
    }

    private List<ChangeItem> distinctChanges(List<ChangeItem> items) {
        Map<String, ChangeItem> byId = new LinkedHashMap<>();
        for (ChangeItem i : items) if (i != null) byId.putIfAbsent(i.id(), i);
        return new ArrayList<>(byId.values());
    }

    private String haystack(ChangeItem c) {
        return String.join("\n", safeStr(c.path()), safeStr(c.detail()), safeStr(c.oldValue()), safeStr(c.newValue()));
    }

    private boolean containsAny(String haystack, String... needles) {
        String h = haystack.toLowerCase(Locale.ROOT);
        for (String n : needles) if (h.contains(n.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    private boolean containsValue(ChangeItem c, String value) {
        if (isBlank(value) || "<absent>".equals(value) || "<unavailable>".equals(value)) return false;
        String v = value.trim();
        if (v.length() < 3) return false;
        String h = haystack(c);
        if (h.contains(v)) return true;
        // try without surrounding quotes
        String uq = v.replace("\"", "");
        return uq.length() >= 3 && h.contains(uq);
    }

    private String lastPathSegment(String path) {
        if (isBlank(path)) return "";
        String p = path.replace("]", "").replace("[", ".");
        int dot = p.lastIndexOf('.');
        int slash = p.lastIndexOf('/');
        int idx = Math.max(dot, slash);
        String seg = idx >= 0 ? p.substring(idx + 1) : p;
        return seg.replace("$", "").trim();
    }

    private static boolean looksNumeric(String... values) {
        boolean any = false;
        for (String v : values) {
            if (isBlank(v)) continue;
            String t = v.trim();
            try {
                new java.math.BigDecimal(t);
                any = true;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return any;
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }
    private static String safeStr(String s) { return s == null ? "" : s; }
    private static <T> List<T> safe(List<T> list) { return list == null ? List.of() : list; }
    private static List<String> distinctStrings(List<String> in) { return in == null ? List.of() : in.stream().filter(s -> !isBlank(s)).distinct().toList(); }
}
