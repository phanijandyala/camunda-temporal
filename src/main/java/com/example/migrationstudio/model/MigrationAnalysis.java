package com.example.migrationstudio.model;

import java.util.List;

public record MigrationAnalysis(
    String id,
    String projectName,
    String engine,
    String targetSdk,
    String createdAt,
    SourceSnapshot source,
    ProcessInfo process,
    ProcessModel processModel,
    CodeAnalysis codeAnalysis,
    ScoreSummary score,
    List<Finding> findings,
    List<ResolutionItem> resolutionItems,
    List<String> recommendations,
    List<String> deliveryOptions
) {
}

