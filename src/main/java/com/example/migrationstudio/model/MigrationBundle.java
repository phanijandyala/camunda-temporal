package com.example.migrationstudio.model;

import java.util.List;

public record MigrationBundle(
    String projectName,
    String rootDirectory,
    BundleManifest manifest,
    List<BundleFile> files
) {
}

