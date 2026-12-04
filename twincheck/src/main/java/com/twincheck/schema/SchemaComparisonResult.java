package com.twincheck.schema;

import java.util.ArrayList;
import java.util.List;

public final class SchemaComparisonResult {
    private SchemaSnapshot preMigration;
    private SchemaSnapshot postMigration;
    private List<SchemaDifference> differences = new ArrayList<>();

    public SchemaSnapshot getPreMigration() { return preMigration; }
    public void setPreMigration(SchemaSnapshot preMigration) { this.preMigration = preMigration; }
    public SchemaSnapshot getPostMigration() { return postMigration; }
    public void setPostMigration(SchemaSnapshot postMigration) { this.postMigration = postMigration; }
    public List<SchemaDifference> getDifferences() { return differences; }
    public void setDifferences(List<SchemaDifference> differences) { this.differences = differences; }
}
