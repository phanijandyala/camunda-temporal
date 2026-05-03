package com.example.migrationstudio.model;

import java.util.List;
import java.util.Map;

public record CodeAnalysis(
    boolean codeProvided,
    int complexityScore,
    List<String> hotspots,
    Map<String, Integer> integrationSignals,
    List<String> languageHints,
    int lineCount,
    int linkCoverage,
    List<CodeLink> links
) {
}

