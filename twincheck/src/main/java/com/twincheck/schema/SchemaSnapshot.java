package com.twincheck.schema;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SchemaSnapshot {
    private List<TableSchema> tables = new ArrayList<>();

    public List<TableSchema> getTables() { return tables; }
    public void setTables(List<TableSchema> tables) { this.tables = tables; }

    public Map<String, TableSchema> byName() {
        Map<String, TableSchema> map = new LinkedHashMap<>();
        for (TableSchema t : tables) map.put(t.getName(), t);
        return map;
    }

    public static final class TableSchema {
        private String name;
        private List<ColumnSchema> columns = new ArrayList<>();
        private List<String> primaryKey = new ArrayList<>();
        private List<ForeignKeySchema> foreignKeys = new ArrayList<>();
        private List<IndexSchema> indexes = new ArrayList<>();

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public List<ColumnSchema> getColumns() { return columns; }
        public void setColumns(List<ColumnSchema> columns) { this.columns = columns; }
        public List<String> getPrimaryKey() { return primaryKey; }
        public void setPrimaryKey(List<String> primaryKey) { this.primaryKey = primaryKey; }
        public List<ForeignKeySchema> getForeignKeys() { return foreignKeys; }
        public void setForeignKeys(List<ForeignKeySchema> foreignKeys) { this.foreignKeys = foreignKeys; }
        public List<IndexSchema> getIndexes() { return indexes; }
        public void setIndexes(List<IndexSchema> indexes) { this.indexes = indexes; }
    }

    public static final class ColumnSchema {
        private String name;
        private String dataType;
        private String typeName;
        private Integer columnSize;
        private Integer numericPrecision;
        private Integer numericScale;
        private boolean nullable;
        private String columnDefault;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getDataType() { return dataType; }
        public void setDataType(String dataType) { this.dataType = dataType; }
        public String getTypeName() { return typeName; }
        public void setTypeName(String typeName) { this.typeName = typeName; }
        public Integer getColumnSize() { return columnSize; }
        public void setColumnSize(Integer columnSize) { this.columnSize = columnSize; }
        public Integer getNumericPrecision() { return numericPrecision; }
        public void setNumericPrecision(Integer numericPrecision) { this.numericPrecision = numericPrecision; }
        public Integer getNumericScale() { return numericScale; }
        public void setNumericScale(Integer numericScale) { this.numericScale = numericScale; }
        public boolean isNullable() { return nullable; }
        public void setNullable(boolean nullable) { this.nullable = nullable; }
        public String getColumnDefault() { return columnDefault; }
        public void setColumnDefault(String columnDefault) { this.columnDefault = columnDefault; }
    }

    public static final class ForeignKeySchema {
        private String name;
        private String column;
        private String referencedTable;
        private String referencedColumn;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getColumn() { return column; }
        public void setColumn(String column) { this.column = column; }
        public String getReferencedTable() { return referencedTable; }
        public void setReferencedTable(String referencedTable) { this.referencedTable = referencedTable; }
        public String getReferencedColumn() { return referencedColumn; }
        public void setReferencedColumn(String referencedColumn) { this.referencedColumn = referencedColumn; }
    }

    public static final class IndexSchema {
        private String name;
        private List<String> columns = new ArrayList<>();
        private boolean unique;
        private boolean primary;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public List<String> getColumns() { return columns; }
        public void setColumns(List<String> columns) { this.columns = columns; }
        public boolean isUnique() { return unique; }
        public void setUnique(boolean unique) { this.unique = unique; }
        public boolean isPrimary() { return primary; }
        public void setPrimary(boolean primary) { this.primary = primary; }
    }
}
