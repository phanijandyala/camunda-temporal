package com.example.migrationstudio.model;

import java.util.List;

public record CodeLink(
    String elementId,
    String elementName,
    boolean matched,
    String matchedToken,
    List<String> tokens,
    String type
) {
}

