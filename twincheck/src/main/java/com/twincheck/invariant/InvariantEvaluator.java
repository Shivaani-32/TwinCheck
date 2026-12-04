package com.twincheck.invariant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.twincheck.config.InvariantConfig;
import com.twincheck.config.RunnerConfig;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

@Component
public final class InvariantEvaluator {
    private final ObjectMapper yaml = new ObjectMapper(new YAMLFactory())
            .setPropertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE);

    public List<InvariantConfig> loadInvariants(RunnerConfig config) throws IOException {
        List<InvariantConfig> all = new ArrayList<>();
        if (config.getInvariants() != null) all.addAll(config.getInvariants());
        if (config.getInvariantsFile() != null && !config.getInvariantsFile().isBlank()) {
            Path p = Path.of(config.getInvariantsFile());
            if (!Files.isRegularFile(p)) throw new IOException("Invariants file not found: " + p);
            InvariantsFile file = yaml.readValue(p.toFile(), InvariantsFile.class);
            if (file.getInvariants() != null) all.addAll(file.getInvariants());
        }
        return all;
    }

    public List<InvariantEvaluation> evaluateAll(List<InvariantConfig> invariants,
                                                 String oldJdbc, String newJdbc,
                                                 String user, String password) {
        List<InvariantEvaluation> results = new ArrayList<>();
        for (InvariantConfig inv : invariants) {
            results.add(evaluate(inv, oldJdbc, newJdbc, user, password));
        }
        return results;
    }

    public InvariantEvaluation evaluate(InvariantConfig inv, String oldJdbc, String newJdbc,
                                        String user, String password) {
        InvariantEvaluation eval = new InvariantEvaluation();
        eval.setName(inv.getName());
        eval.setSeverity(inv.getSeverity() == null ? "CRITICAL" : inv.getSeverity().toUpperCase());
        eval.setDescription(inv.getDescription());
        eval.setSql(inv.getSql());
        eval.setCondition(inv.getCondition() == null ? "zero_rows" : inv.getCondition());
        InvariantEvaluation.VersionResult oldRes = runAgainst(inv, oldJdbc, user, password);
        InvariantEvaluation.VersionResult newRes = runAgainst(inv, newJdbc, user, password);
        eval.setOldVersion(oldRes);
        eval.setNewVersion(newRes);
        classify(eval, oldRes, newRes);
        return eval;
    }

    private InvariantEvaluation.VersionResult runAgainst(InvariantConfig inv, String jdbcUrl,
                                                          String user, String password) {
        InvariantEvaluation.VersionResult r = new InvariantEvaluation.VersionResult();
        if (inv.getSql() == null || inv.getSql().isBlank()) {
            r.setInconclusive(true);
            r.setError("Invariant SQL is empty");
            return r;
        }
        try (Connection conn = DriverManager.getConnection(jdbcUrl, user, password);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(inv.getSql())) {
            ResultSetMetaData meta = rs.getMetaData();
            int cols = meta.getColumnCount();
            List<String> rows = new ArrayList<>();
            int count = 0;
            while (rs.next()) {
                count++;
                if (rows.size() < 20) {
                    StringBuilder sb = new StringBuilder("{");
                    for (int i = 1; i <= cols; i++) {
                        if (i > 1) sb.append(", ");
                        sb.append(meta.getColumnLabel(i)).append("=").append(rs.getString(i));
                    }
                    rows.add(sb.append("}").toString());
                }
            }
            r.setViolatingRowCount(count);
            r.setViolatingRows(rows);
            boolean pass = evaluateCondition(inv.getCondition(), count);
            r.setPassed(pass);
            r.setInconclusive(false);
        } catch (Exception e) {
            r.setInconclusive(true);
            r.setPassed(false);
            r.setError(root(e));
        }
        return r;
    }

    private boolean evaluateCondition(String condition, int count) {
        String c = condition == null ? "zero_rows" : condition.toLowerCase().trim();
        return switch (c) {
            case "non_empty", "not_empty", "rows_exist" -> count > 0;
            default -> count == 0; // zero_rows
        };
    }

    private void classify(InvariantEvaluation eval, InvariantEvaluation.VersionResult oldR,
                          InvariantEvaluation.VersionResult newR) {
        if (oldR.isInconclusive() || newR.isInconclusive()) {
            eval.setClassification("INCONCLUSIVE");
            eval.setDetail("Invariant evaluation inconclusive: "
                    + (oldR.getError() != null ? "old=" + oldR.getError() + " " : "")
                    + (newR.getError() != null ? "new=" + newR.getError() : ""));
            return;
        }
        boolean oldPass = oldR.isPassed();
        boolean newPass = newR.isPassed();
        if (oldPass && newPass) {
            eval.setClassification("EQUIVALENT_BEHAVIOUR");
            eval.setDetail("Invariant holds on both old and new versions.");
        } else if (!oldPass && !newPass) {
            eval.setClassification("INVARIANT_VIOLATION");
            eval.setDetail("Invariant violated on both versions (old is not proof of correctness). oldRows="
                    + oldR.getViolatingRowCount() + " newRows=" + newR.getViolatingRowCount());
        } else if (oldPass && !newPass) {
            eval.setClassification("INVARIANT_VIOLATION");
            eval.setDetail("Invariant holds on old version but is violated on new version. newRows="
                    + newR.getViolatingRowCount());
        } else {
            // !oldPass && newPass - behavioural difference, old was violating
            eval.setClassification("BEHAVIOURAL_DIFFERENCE");
            eval.setDetail("Invariant violated on old version but holds on new version. oldRows="
                    + oldR.getViolatingRowCount());
        }
    }

    private String root(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
