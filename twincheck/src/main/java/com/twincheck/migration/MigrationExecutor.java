package com.twincheck.migration;

import java.nio.file.Path;
import java.util.List;

/** Extension point for migration execution. Implementations must only target the approved JDBC URL. */
public interface MigrationExecutor {
    String id();

    MigrationExecutionResult execute(MigrationRequest request);

    record MigrationRequest(String targetJdbcUrl, String username, String password,
                            List<Path> scripts, String forbiddenJdbcUrl) {
    }
}
