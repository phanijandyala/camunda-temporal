package com.example.migrationstudio.model;

public record ScoreSummary(
    String automationBand,
    int automationScore,
    int confidenceScore,
    int coveragePercent,
    String manualEffort,
    String summary
) {
}

