package com.example.migrationstudio.model;

import java.util.List;
import java.util.Map;

public record ProcessModel(
    ProcessInfo process,
    List<ProcessElement> elements,
    Map<String, Integer> counts,
    Map<String, Integer> rawStats,
    Map<String, Integer> features,
    Map<String, List<String>> dependencies
) {
}

