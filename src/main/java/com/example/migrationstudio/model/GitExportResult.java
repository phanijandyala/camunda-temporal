package com.example.migrationstudio.model;

public record GitExportResult(
    String repoRoot,
    String branch,
    String exportRoot,
    boolean initialized,
    boolean committed,
    String commitMessage,
    String commitSha
) {
}

