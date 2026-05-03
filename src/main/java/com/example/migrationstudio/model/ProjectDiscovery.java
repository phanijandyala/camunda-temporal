package com.example.migrationstudio.model;

import java.util.List;

public record ProjectDiscovery(
    String projectName,
    String engine,
    String archiveName,
    int archiveEntryCount,
    int bpmnFileCount,
    int codeFileCount,
    int configFileCount,
    boolean codeContextTruncated,
    List<String> detectedLanguages,
    List<String> notes,
    String codeContext,
    List<DiscoveredProcess> processes
) {
}
