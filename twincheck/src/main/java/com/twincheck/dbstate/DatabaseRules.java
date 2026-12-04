package com.twincheck.dbstate;

import com.twincheck.config.RunnerConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** All database normalization rules, recorded verbatim in every report. */
public final class DatabaseRules {
    public static final String IGNORE = "IGNORE";
    public static final String TRUNCATE_TO_SECONDS = "TRUNCATE_TO_SECONDS";
    public static final String NONE = "NONE";

    private final List<String> timestampColumns;
    private final String timestampStrategy;
    private final List<String> ignoredColumns;
    private final List<IdMapping> idMappings;

    public DatabaseRules(RunnerConfig config) {
        this.timestampColumns = List.copyOf(config.getTimestampColumns());
        this.timestampStrategy = config.getTimestampStrategy().toUpperCase();
        if (!List.of(IGNORE, TRUNCATE_TO_SECONDS, NONE).contains(this.timestampStrategy)) {
            throw new IllegalArgumentException("Unknown timestamp strategy: " + this.timestampStrategy);
        }
        this.ignoredColumns = List.copyOf(config.getIgnoredDatabaseColumns());
        this.idMappings = config.getIdMappings().stream().map(IdMapping::parse).toList();
    }

    public String getTimestampStrategy() {
        return timestampStrategy;
    }

    public String timestampRuleFor(String table, String column) {
        for (String rule : timestampColumns) {
            String normalized = rule.replace("*.", "");
            if (column.equals(normalized) || (table + "." + column).equals(rule)) {
                return rule;
            }
        }
        return null;
    }

    public String ignoredColumnRuleFor(String table, String column) {
        for (String rule : ignoredColumns) {
            if (column.equals(rule) || (table + "." + column).equals(rule)) {
                return rule;
            }
        }
        return null;
    }

    /**
     * Global mappings are deliberately NOT applied to foreign-key columns: doing so could hide a
     * broken reference. Only an explicitly scoped mapping may remap a foreign key.
     */
    public String canonicalize(String table, String column, String value, List<String> appliedRules,
                               boolean foreignKeyColumn) {
        for (IdMapping mapping : idMappings) {
            if (foreignKeyColumn && mapping.isGlobal()) {
                continue;
            }
            if (mapping.appliesTo(table, column) && !mapping.canonicalize(value).equals(value)) {
                appliedRules.add("ID mapping " + mapping);
                return mapping.canonicalize(value);
            }
        }
        return value;
    }

    public boolean hasGlobalMappingMatching(String value) {
        return idMappings.stream().anyMatch(mapping -> mapping.isGlobal()
                && !mapping.canonicalize(value).equals(value));
    }

    public boolean hasExplicitMappingFor(String table, String column) {
        return idMappings.stream().anyMatch(mapping -> !mapping.isGlobal()
                && mapping.appliesTo(table, column));
    }

    /** Applies configured mappings to primary-key tokens before rows are matched. */
    public String canonicalizePrimaryKey(String table, List<String> keyColumns, String key,
                                         List<String> appliedRules, Set<String> foreignKeyColumns) {
        List<String> tokens = PrimaryKey.split(key);
        for (int i = 0; i < tokens.size() && i < keyColumns.size(); i++) {
            String column = keyColumns.get(i);
            tokens.set(i, canonicalize(table, column, tokens.get(i), appliedRules,
                    foreignKeyColumns.contains(table + "." + column)));
        }
        return PrimaryKey.of(tokens);
    }

    public List<String> describe() {
        List<String> rules = new ArrayList<>();
        rules.add("Timestamp columns: " + timestampColumns);
        rules.add("Timestamp strategy: " + timestampStrategy
                + (IGNORE.equals(timestampStrategy) ? " (values differ but are not reported; evidence preserved)" : ""));
        rules.add("Ignored database columns: " + ignoredColumns);
        rules.add("Generated-ID mappings: " + (idMappings.isEmpty() ? "none" : idMappings));
        rules.add("Foreign-key ID policy: global mappings are NOT applied to FK columns; "
                + "only explicitly scoped table.column mappings are");
        rules.add("Primary keys: composite keys are matched component-by-component");
        rules.add("Numeric comparison: value and decimal scale are both compared");
        return rules;
    }
}
