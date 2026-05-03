package com.example.migrationstudio.model;

public record Finding(
    String category,
    String elementId,
    String elementName,
    String message,
    String severity,
    String suggestedPattern,
    String type
) {
}

