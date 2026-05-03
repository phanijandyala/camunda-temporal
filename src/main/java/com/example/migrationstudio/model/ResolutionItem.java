package com.example.migrationstudio.model;

public record ResolutionItem(
    String id,
    String owner,
    String sourceElementId,
    String sourceElementName,
    String sourceType,
    String status,
    String summary,
    String suggestedPattern,
    String note,
    String severity
) {
}

