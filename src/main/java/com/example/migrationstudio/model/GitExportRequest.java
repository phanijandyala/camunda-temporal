package com.example.migrationstudio.model;

public record GitExportRequest(
    MigrationAnalysis analysis,
    String repositoryPath,
    String branchName,
    String commitMessage,
    Boolean initializeRepo
) {
}

