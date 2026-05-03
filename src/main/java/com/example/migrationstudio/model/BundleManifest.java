package com.example.migrationstudio.model;

import java.util.List;

public record BundleManifest(
    String createdAt,
    int fileCount,
    List<String> generatedArtifacts,
    String projectName,
    String rootDirectory,
    String targetSdk
) {
}

