package com.example.migrationstudio.service;

import com.example.migrationstudio.model.AnalysisEnvelope;
import com.example.migrationstudio.model.CodeAnalysis;
import com.example.migrationstudio.model.Finding;
import com.example.migrationstudio.model.MigrationAnalysis;
import com.example.migrationstudio.model.MigrationRequest;
import com.example.migrationstudio.model.ProcessElement;
import com.example.migrationstudio.model.ProcessModel;
import com.example.migrationstudio.model.ResolutionItem;
import com.example.migrationstudio.model.ScoreSummary;
import com.example.migrationstudio.model.SourceSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class MigrationAnalysisService {
  private final BpmnParserService parserService;
  private final CodeContextAnalyzer codeContextAnalyzer;

  public MigrationAnalysisService(BpmnParserService parserService, CodeContextAnalyzer codeContextAnalyzer) {
    this.parserService = parserService;
    this.codeContextAnalyzer = codeContextAnalyzer;
  }

  public MigrationAnalysis analyze(MigrationRequest request) {
    var projectName = request.projectName() == null || request.projectName().isBlank()
        ? "Migration pilot"
        : request.projectName().trim();
    var engine = request.engine() == null || request.engine().isBlank()
        ? "camunda"
        : request.engine().trim();

    ProcessModel processModel = parserService.parse(request.bpmnXml());
    CodeAnalysis codeAnalysis = codeContextAnalyzer.analyze(request.codeContext(), processModel);
    List<Finding> findings = buildFindings(processModel, codeAnalysis);
    List<ResolutionItem> resolutionItems = buildResolutionItems(findings);
    ScoreSummary score = computeScore(processModel, codeAnalysis, findings, resolutionItems);
    List<String> recommendations = buildRecommendations(processModel, codeAnalysis, findings);

    return new MigrationAnalysis(
        UUID.randomUUID().toString(),
        projectName,
        engine,
        "temporal-java",
        Instant.now().toString(),
        new SourceSnapshot(request.bpmnXml(), request.codeContext() == null ? "" : request.codeContext()),
        processModel.process(),
        processModel,
        codeAnalysis,
        score,
        findings,
        resolutionItems,
        recommendations,
        List.of("download-bundle", "git-commit")
    );
  }

  public MigrationAnalysis requireAnalysis(AnalysisEnvelope envelope) {
    if (envelope == null || envelope.analysis() == null) {
      throw new IllegalArgumentException("A migration analysis payload is required.");
    }
    return envelope.analysis();
  }

  private List<Finding> buildFindings(ProcessModel processModel, CodeAnalysis codeAnalysis) {
    var findings = new ArrayList<Finding>();
    var codeLinks = codeAnalysis.links().stream()
        .collect(Collectors.toMap(item -> item.elementId(), item -> item));

    for (var element : processModel.elements()) {
      if ("unsupported".equals(element.classification())) {
        findings.add(new Finding(
            "unsupported-construct",
            element.id(),
            element.name(),
            element.type() + " is not automatically converted in the current MVP and requires guided completion.",
            "blocker",
            temporalPattern(element),
            element.type()
        ));
      } else if ("partial".equals(element.classification())) {
        findings.add(new Finding(
            "partial-support",
            element.id(),
            element.name(),
            element.type() + " has partial conversion support and should be reviewed before export.",
            "warning",
            temporalPattern(element),
            element.type()
        ));
      }

      if ("userTask".equals(element.type())) {
        findings.add(new Finding(
            "human-task",
            element.id(),
            element.name(),
            "Human task semantics must be confirmed in the application layer before go-live.",
            "warning",
            temporalPattern(element),
            element.type()
        ));
      }

      if (element.hasMultiInstance()) {
        findings.add(new Finding(
            "multi-instance",
            element.id(),
            element.name(),
            "Multi-instance execution needs an explicit concurrency strategy in Temporal.",
            "blocker",
            "Split into child workflows or bounded activity fan-out with deterministic aggregation.",
            element.type()
        ));
      }

      boolean hasCodeReference = List.of(
              element.references().getOrDefault("delegateClass", ""),
              element.references().getOrDefault("delegateExpression", ""),
              element.references().getOrDefault("connectorId", ""),
              element.references().getOrDefault("calledElement", ""),
              element.references().getOrDefault("decisionRef", "")
          )
          .stream()
          .anyMatch(value -> !value.isBlank());

      var link = codeLinks.get(element.id());
      if (hasCodeReference && codeAnalysis.codeProvided() && link != null && !link.matched()) {
        findings.add(new Finding(
            "code-link",
            element.id(),
            element.name(),
            "The referenced delegate or connector could not be matched in the uploaded code context.",
            "warning",
            "Attach the implementation source or manually map this dependency before delivery.",
            element.type()
        ));
      }
    }

    if (!codeAnalysis.codeProvided() && processModel.rawStats().getOrDefault("totalFlowNodes", 0) > 0) {
      findings.add(new Finding(
          "code-context",
          processModel.process().id(),
          processModel.process().name(),
          "No code context was provided, so the automation score is based only on process structure.",
          "warning",
          "Upload delegate, integration, and worker code to improve scoring accuracy.",
          "process"
      ));
    }

    if (codeAnalysis.integrationSignals().getOrDefault("rest", 0) > 0) {
      findings.add(new Finding(
          "integration",
          processModel.process().id(),
          processModel.process().name(),
          "REST integrations are present and need Temporal-friendly retry, timeout, and idempotency review.",
          "warning",
          "Wrap external calls in activities and verify side-effect safety under retries.",
          "integration"
      ));
    }

    if (codeAnalysis.integrationSignals().getOrDefault("messaging", 0) > 0) {
      findings.add(new Finding(
          "integration",
          processModel.process().id(),
          processModel.process().name(),
          "Messaging dependencies were detected and may need explicit acknowledgment and replay-safe patterns.",
          "warning",
          "Review producer and consumer semantics and isolate non-idempotent side effects.",
          "integration"
      ));
    }

    return findings.stream()
        .sorted(Comparator.comparingInt(item -> severityRank(item.severity())))
        .toList();
  }

  private List<ResolutionItem> buildResolutionItems(List<Finding> findings) {
    var items = new ArrayList<ResolutionItem>();
    int index = 1;
    for (var finding : findings) {
      items.add(new ResolutionItem(
          "R-" + String.format("%03d", index++),
          ownerForCategory(finding.category()),
          finding.elementId(),
          finding.elementName(),
          finding.type(),
          "open",
          finding.message(),
          finding.suggestedPattern(),
          "",
          finding.severity()
      ));
    }
    return List.copyOf(items);
  }

  private ScoreSummary computeScore(
      ProcessModel processModel,
      CodeAnalysis codeAnalysis,
      List<Finding> findings,
      List<ResolutionItem> resolutionItems
  ) {
    int total = Math.max(1, processModel.rawStats().getOrDefault("totalFlowNodes", 0));
    double weightedCoverage = (
        processModel.rawStats().getOrDefault("supportedFlowNodes", 0)
            + processModel.rawStats().getOrDefault("partialFlowNodes", 0) * 0.55
    ) * 100.0 / total;

    long blockerCount = findings.stream().filter(item -> "blocker".equals(item.severity())).count();
    long warningCount = findings.stream().filter(item -> "warning".equals(item.severity())).count();
    long unresolvedCodeLinks = codeAnalysis.links().stream().filter(link -> !link.matched()).count();
    int integrationPressure = codeAnalysis.integrationSignals().getOrDefault("total", 0) * 3;
    int extensionPressure =
        processModel.features().getOrDefault("engineExtensions", 0) * 2
            + processModel.features().getOrDefault("multiInstance", 0) * 8
            + processModel.features().getOrDefault("compensation", 0) * 12;
    double codePenalty = codeAnalysis.codeProvided()
        ? unresolvedCodeLinks * 6 + Math.max(0, codeAnalysis.complexityScore() - 40) * 0.4
        : processModel.rawStats().getOrDefault("totalFlowNodes", 0) > 0 ? 12 : 0;

    int automationScore = TextUtils.clamp(
        (int) Math.round(weightedCoverage - blockerCount * 8 - warningCount * 3 - integrationPressure - extensionPressure - codePenalty + 24),
        8,
        94
    );

    int confidenceScore = TextUtils.clamp(
        (int) Math.round(
            74
                + codeAnalysis.linkCoverage() * 0.16
                - blockerCount * 7
                - warningCount * 2
                - (codeAnalysis.codeProvided() ? 0 : 12)
                - processModel.features().getOrDefault("engineExtensions", 0) * 1.5
        ),
        22,
        93
    );

    String automationBand = automationScore >= 75 ? "high" : automationScore >= 50 ? "medium" : "low";
    int manualEffortScore =
        resolutionItems.size() * 6
            + (int) blockerCount * 8
            + codeAnalysis.complexityScore() / 12
            + processModel.features().getOrDefault("multiInstance", 0) * 10;
    String manualEffort = manualEffortScore >= 60 ? "high" : manualEffortScore >= 30 ? "medium" : "low";

    String summary = switch (automationBand) {
      case "high" -> "Most structural workflow behavior can be scaffolded automatically.";
      case "medium" -> "The workflow skeleton is automatable, but integration and human review work remain substantial.";
      default -> "Use the score primarily for planning; manual completion will dominate this migration.";
    };

    return new ScoreSummary(
        automationBand,
        automationScore,
        confidenceScore,
        (int) Math.round(weightedCoverage),
        manualEffort,
        summary
    );
  }

  private List<String> buildRecommendations(ProcessModel processModel, CodeAnalysis codeAnalysis, List<Finding> findings) {
    var recommendations = new ArrayList<String>();

    if (!codeAnalysis.codeProvided()) {
      recommendations.add("Attach delegate, connector, and worker source code to improve automation confidence.");
    }
    if (processModel.features().getOrDefault("multiInstance", 0) > 0) {
      recommendations.add("Design an explicit Temporal fan-out/fan-in strategy for multi-instance behavior before conversion.");
    }
    if (findings.stream().anyMatch(item -> "human-task".equals(item.category()))) {
      recommendations.add("Decide how user tasks map to signals, updates, SLAs, and reviewer audit data.");
    }
    if (findings.stream().anyMatch(item -> "integration".equals(item.category()))) {
      recommendations.add("Review external side effects for idempotency, timeout policy, and retry safety.");
    }
    if (findings.stream().anyMatch(item -> "unsupported-construct".equals(item.category()))) {
      recommendations.add("Treat unsupported constructs as guided completion items, not silent scaffolding gaps.");
    }

    return TextUtils.uniqueList(recommendations).stream().limit(5).toList();
  }

  private int severityRank(String severity) {
    return switch (severity) {
      case "blocker" -> 0;
      case "warning" -> 1;
      default -> 2;
    };
  }

  private String ownerForCategory(String category) {
    return switch (category) {
      case "human-task" -> "product-owner";
      case "code-link", "integration" -> "integration-engineer";
      default -> "workflow-engineer";
    };
  }

  private String temporalPattern(ProcessElement element) {
    return switch (element.type()) {
      case "serviceTask" -> "Map to a Temporal activity with explicit retries, timeouts, and idempotency guards.";
      case "userTask" -> "Model as a wait state backed by signals or updates from the application layer.";
      case "exclusiveGateway" -> "Translate conditional sequence flow rules into deterministic workflow branching.";
      case "parallelGateway" -> "Fan out into concurrent promises or child workflows and rejoin explicitly.";
      case "subProcess" -> "Keep inline for MVP or split into a child workflow when lifecycle boundaries matter.";
      case "businessRuleTask" -> "Port the rule execution behind an activity or decision service and review DMN behavior manually.";
      case "boundaryEvent", "intermediateCatchEvent" -> "Translate timer waits directly and review non-timer trigger semantics manually.";
      default -> "Review this construct manually and attach it to the nearest deterministic Temporal pattern.";
    };
  }
}
