package com.example.migrationstudio.model;

import java.util.Map;

public record ProcessElement(
    String id,
    String name,
    String type,
    String classification,
    boolean hasTimer,
    boolean hasMultiInstance,
    Map<String, String> attributes,
    Map<String, String> references
) {
}

