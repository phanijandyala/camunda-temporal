package com.example.migrationstudio.model;

public record MigrationRequest(
    String projectName,
    String engine,
    String bpmnXml,
    String codeContext
) {
}

