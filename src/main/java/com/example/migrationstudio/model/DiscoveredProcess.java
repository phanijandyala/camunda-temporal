package com.example.migrationstudio.model;

import java.util.List;

public record DiscoveredProcess(
    String processRef,
    String processId,
    String processName,
    String sourcePath,
    String bpmnXml,
    int flowNodeCount,
    int supportedFlowNodes,
    int partialFlowNodes,
    int unsupportedFlowNodes,
    List<String> delegates,
    List<String> forms,
    List<String> decisionRefs,
    List<String> calledElements
) {
}
