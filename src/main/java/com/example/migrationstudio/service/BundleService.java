package com.example.migrationstudio.service;

import com.example.migrationstudio.model.ArchivePayload;
import com.example.migrationstudio.model.BundleFile;
import com.example.migrationstudio.model.BundleManifest;
import com.example.migrationstudio.model.MigrationAnalysis;
import com.example.migrationstudio.model.MigrationBundle;
import com.example.migrationstudio.model.ProcessElement;
import com.example.migrationstudio.model.ResolutionItem;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Service;

@Service
public class BundleService {
  private final ObjectMapper objectMapper;

  public BundleService(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public MigrationBundle buildBundle(MigrationAnalysis analysis) {
    if (analysis == null || analysis.process() == null || analysis.processModel() == null) {
      throw new IllegalArgumentException("A valid migration analysis payload is required before building the bundle.");
    }

    var generatedProject = generateTemporalProject(analysis);
    var rootDirectory = TextUtils.slugify(analysis.projectName()) + "-temporal-bundle";
    var files = new ArrayList<BundleFile>();

    files.add(new BundleFile("README.md", bundleReadme(analysis)));
    files.add(new BundleFile("source/process.bpmn", analysis.source().bpmnXml()));
    if (analysis.source().codeContext() != null && !analysis.source().codeContext().isBlank()) {
      files.add(new BundleFile("source/code-context.txt", analysis.source().codeContext()));
    }

    files.addAll(generatedProject.files());
    files.add(new BundleFile("migration/assessment.json", prettyJson(exportedAssessment(analysis)) + "\n"));
    files.add(new BundleFile("migration/assessment.md", assessmentMarkdown(analysis) + "\n"));
    files.add(new BundleFile("migration/findings.json", prettyJson(analysis.findings()) + "\n"));
    files.add(new BundleFile("migration/resolution-items.json", prettyJson(analysis.resolutionItems()) + "\n"));
    files.add(new BundleFile("migration/traceability.json", prettyJson(generatedProject.traceability()) + "\n"));

    var manifest = new BundleManifest(
        analysis.createdAt(),
        files.size() + 1,
        generatedProject.files().stream().map(BundleFile::path).toList(),
        analysis.projectName(),
        rootDirectory,
        analysis.targetSdk()
    );
    files.add(new BundleFile("migration/manifest.json", prettyJson(manifest) + "\n"));

    return new MigrationBundle(
        analysis.projectName(),
        rootDirectory,
        manifest,
        List.copyOf(files)
    );
  }

  public ArchivePayload createArchive(MigrationBundle bundle) {
    try {
      var output = new ByteArrayOutputStream();
      try (var zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
        for (var file : bundle.files()) {
          var entry = new ZipEntry(bundle.rootDirectory() + "/" + file.path());
          zip.putNextEntry(entry);
          zip.write(file.content().getBytes(StandardCharsets.UTF_8));
          zip.closeEntry();
        }
      }
      return new ArchivePayload(bundle.rootDirectory() + ".zip", output.toByteArray());
    } catch (Exception exception) {
      throw new IllegalStateException("Failed to build the downloadable migration archive.", exception);
    }
  }

  private Map<String, Object> exportedAssessment(MigrationAnalysis analysis) {
    var payload = new LinkedHashMap<String, Object>();
    payload.put("projectName", analysis.projectName());
    payload.put("engine", analysis.engine());
    payload.put("targetSdk", analysis.targetSdk());
    payload.put("createdAt", analysis.createdAt());
    payload.put("process", analysis.process());
    payload.put("processModel", analysis.processModel());
    payload.put("codeAnalysis", analysis.codeAnalysis());
    payload.put("score", analysis.score());
    payload.put("findings", analysis.findings());
    payload.put("resolutionItems", analysis.resolutionItems());
    payload.put("recommendations", analysis.recommendations());
    return payload;
  }

  private String assessmentMarkdown(MigrationAnalysis analysis) {
    return """
        # %s

        ## Assessment

        - Automation score: %d/100
        - Confidence: %d/100
        - Coverage estimate: %d%%
        - Manual effort: %s

        ## Recommendations

        %s
        """.formatted(
        analysis.projectName(),
        analysis.score().automationScore(),
        analysis.score().confidenceScore(),
        analysis.score().coveragePercent(),
        analysis.score().manualEffort(),
        analysis.recommendations().isEmpty()
            ? "- No additional recommendations."
            : analysis.recommendations().stream().map(item -> "- " + item).collect(Collectors.joining("\n"))
    );
  }

  private String bundleReadme(MigrationAnalysis analysis) {
    return """
        # %s Temporal Migration Bundle

        This bundle was generated by BPMN Migration Studio.

        ## What is included

        - `temporal/`: generated Temporal Java scaffold
        - `migration/assessment.json`: scored migration assessment
        - `migration/findings.json`: unsupported or review-required items
        - `migration/resolution-items.json`: guided human-in-the-loop work queue
        - `migration/traceability.json`: source-to-target mapping
        - `source/`: input BPMN and optional code snapshot

        ## Next steps

        1. Review the generated workflow and activity stubs.
        2. Resolve all blocker items in `migration/resolution-items.json`.
        3. Wire human tasks, unsupported constructs, and external integrations.
        4. Commit the reviewed result into the target repository or deliver the archive.
        """.formatted(analysis.projectName());
  }

  private String prettyJson(Object value) {
    try {
      return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
    } catch (JsonProcessingException exception) {
      throw new IllegalStateException("Failed to serialize migration bundle content.", exception);
    }
  }

  private GeneratedProject generateTemporalProject(MigrationAnalysis analysis) {
    var serviceTasks = analysis.processModel().elements().stream()
        .filter(element -> "serviceTask".equals(element.type()))
        .toList();

    var generatedFiles = List.of(
        buildTemporalPomFile(analysis),
        buildWorkflowInputFile(analysis),
        buildWorkflowResultFile(analysis),
        buildWorkflowInterfaceFile(analysis),
        buildWorkflowImplementationFile(analysis, serviceTasks),
        buildActivitiesInterfaceFile(analysis, serviceTasks),
        buildActivitiesImplementationFile(analysis, serviceTasks),
        buildWorkerBootstrapFile(analysis),
        buildWorkflowStarterFile(analysis)
    );

    return new GeneratedProject(generatedFiles, buildTraceability(analysis, generatedFiles));
  }

  private BundleFile buildTemporalPomFile(MigrationAnalysis analysis) {
    var artifactId = TextUtils.slugify(analysis.projectName()) + "-temporal-migration";
    var content = """
        <project xmlns="http://maven.apache.org/POM/4.0.0"
                 xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                 xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
          <modelVersion>4.0.0</modelVersion>

          <groupId>%s</groupId>
          <artifactId>%s</artifactId>
          <version>0.1.0-SNAPSHOT</version>
          <name>%s</name>

          <properties>
            <maven.compiler.release>17</maven.compiler.release>
            <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
            <temporal.version>1.34.0</temporal.version>
          </properties>

          <dependencies>
            <dependency>
              <groupId>io.temporal</groupId>
              <artifactId>temporal-sdk</artifactId>
              <version>${temporal.version}</version>
            </dependency>
            <dependency>
              <groupId>org.slf4j</groupId>
              <artifactId>slf4j-simple</artifactId>
              <version>2.0.16</version>
              <scope>runtime</scope>
            </dependency>
          </dependencies>
        </project>
        """.formatted(
        javaBasePackage(analysis),
        artifactId,
        workflowBaseName(analysis) + " Temporal Migration"
    );

    return new BundleFile("temporal/pom.xml", content);
  }

  private BundleFile buildWorkflowInputFile(MigrationAnalysis analysis) {
    var packageName = javaBasePackage(analysis);
    var inputClassName = workflowBaseName(analysis) + "Input";
    var content = """
        package %s.model;

        import java.util.Map;

        public record %s(Map<String, Object> state) {
        }
        """.formatted(packageName, inputClassName);

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/model/" + inputClassName + ".java",
        content
    );
  }

  private BundleFile buildWorkflowResultFile(MigrationAnalysis analysis) {
    var packageName = javaBasePackage(analysis);
    var resultClassName = workflowBaseName(analysis) + "Result";
    var unresolved = analysis.resolutionItems().stream().map(ResolutionItem::id).collect(Collectors.joining(", "));
    var content = """
        package %s.model;

        import java.util.List;
        import java.util.Map;

        public record %s(
            String status,
            Map<String, Object> state,
            List<String> unresolvedItems
        ) {
          // Resolution items in the first generated draft: %s
        }
        """.formatted(
        packageName,
        resultClassName,
        unresolved.isBlank() ? "none" : unresolved
    );

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/model/" + resultClassName + ".java",
        content
    );
  }

  private BundleFile buildWorkflowInterfaceFile(MigrationAnalysis analysis) {
    var packageName = javaBasePackage(analysis);
    var baseName = workflowBaseName(analysis);
    var workflowInterfaceName = baseName + "Workflow";
    var inputClassName = baseName + "Input";
    var resultClassName = baseName + "Result";
    var content = """
        package %s.workflow;

        import io.temporal.workflow.WorkflowInterface;
        import io.temporal.workflow.WorkflowMethod;
        import %s.model.%s;
        import %s.model.%s;

        @WorkflowInterface
        public interface %s {
          @WorkflowMethod
          %s run(%s input);
        }
        """.formatted(
        packageName,
        packageName,
        inputClassName,
        packageName,
        resultClassName,
        workflowInterfaceName,
        resultClassName,
        inputClassName
    );

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/workflow/" + workflowInterfaceName + ".java",
        content
    );
  }

  private BundleFile buildWorkflowImplementationFile(MigrationAnalysis analysis, List<ProcessElement> serviceTasks) {
    var packageName = javaBasePackage(analysis);
    var baseName = workflowBaseName(analysis);
    var workflowInterfaceName = baseName + "Workflow";
    var workflowImplementationName = workflowInterfaceName + "Impl";
    var activitiesInterfaceName = baseName + "Activities";
    var inputClassName = baseName + "Input";
    var resultClassName = baseName + "Result";
    var resolutionMap = analysis.resolutionItems().stream()
        .collect(Collectors.toMap(ResolutionItem::sourceElementId, item -> item, (left, right) -> left));

    var builder = new StringBuilder();
    builder.append("package ")
        .append(packageName)
        .append(".workflow;\n\n")
        .append("import io.temporal.activity.ActivityOptions;\n")
        .append("import io.temporal.common.RetryOptions;\n")
        .append("import io.temporal.workflow.Workflow;\n")
        .append("import java.time.Duration;\n")
        .append("import java.util.HashMap;\n")
        .append("import java.util.List;\n")
        .append("import java.util.Map;\n")
        .append("import ")
        .append(packageName)
        .append(".activity.")
        .append(activitiesInterfaceName)
        .append(";\n")
        .append("import ")
        .append(packageName)
        .append(".model.")
        .append(inputClassName)
        .append(";\n")
        .append("import ")
        .append(packageName)
        .append(".model.")
        .append(resultClassName)
        .append(";\n\n")
        .append("public class ")
        .append(workflowImplementationName)
        .append(" implements ")
        .append(workflowInterfaceName)
        .append(" {\n");

    if (!serviceTasks.isEmpty()) {
      builder.append("  private final ")
          .append(activitiesInterfaceName)
          .append(" activities = Workflow.newActivityStub(\n")
          .append("      ")
          .append(activitiesInterfaceName)
          .append(".class,\n")
          .append("      ActivityOptions.newBuilder()\n")
          .append("          .setStartToCloseTimeout(Duration.ofMinutes(10))\n")
          .append("          .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(3).build())\n")
          .append("          .build());\n\n");
    } else {
      builder.append("  // No service task activity stubs were generated for this workflow.\n\n");
    }

    builder.append("  @Override\n")
        .append("  public ")
        .append(resultClassName)
        .append(" run(")
        .append(inputClassName)
        .append(" input) {\n")
        .append("    Map<String, Object> state = new HashMap<>();\n")
        .append("    if (input != null && input.state() != null) {\n")
        .append("      state.putAll(input.state());\n")
        .append("    }\n\n");

    for (var element : analysis.processModel().elements()) {
      var resolution = resolutionMap.get(element.id());
      if (resolution != null) {
        builder.append("    // Resolution item ")
            .append(resolution.id())
            .append(" (")
            .append(resolution.status())
            .append("): ")
            .append(resolution.summary())
            .append("\n");
      }

      switch (element.type()) {
        case "startEvent" -> builder.append("    // Start event: ").append(element.name()).append("\n\n");
        case "endEvent" -> builder.append("    // End event: ").append(element.name()).append("\n\n");
        case "serviceTask" -> builder
            .append("    // Service task: ").append(element.name()).append("\n")
            .append("    activities.")
            .append(activityMethodNameForElement(element))
            .append("(state);\n\n");
        case "userTask" -> builder
            .append("    // Human task: ").append(element.name()).append("\n")
            .append("    // TODO: wire this task to a signal, query, or update handler in the surrounding application.\n\n");
        case "exclusiveGateway" -> builder
            .append("    // Exclusive gateway: ").append(element.name()).append("\n")
            .append("    // TODO: port the outgoing sequence conditions into deterministic branching logic.\n\n");
        case "parallelGateway" -> builder
            .append("    // Parallel gateway: ").append(element.name()).append("\n")
            .append("    // TODO: fan out concurrent branches and rejoin them explicitly.\n\n");
        case "subProcess" -> builder
            .append("    // Sub-process: ").append(element.name()).append("\n")
            .append("    // TODO: keep inline for MVP or extract to a child workflow after boundary semantics are validated.\n\n");
        case "boundaryEvent", "intermediateCatchEvent" -> {
          if (element.hasTimer()) {
            builder.append("    // Timer event: ").append(element.name()).append("\n")
                .append("    Workflow.sleep(Duration.parse(\"")
                .append(element.references().getOrDefault("timeExpression", "PT1H"))
                .append("\"));\n\n");
          } else {
            builder.append("    // Event wait: ").append(element.name()).append("\n")
                .append("    // TODO: model message or signal delivery semantics explicitly in Temporal.\n\n");
          }
        }
        default -> builder
            .append("    // ").append(element.type()).append(": ").append(element.name()).append("\n")
            .append("    // TODO: guided completion required for this construct.\n\n");
      }
    }

    var unresolved = analysis.resolutionItems().stream()
        .filter(item -> !"resolved".equals(item.status()))
        .map(item -> "\"" + item.id() + "\"")
        .collect(Collectors.joining(", "));
    builder.append("    return new ")
        .append(resultClassName)
        .append("(\n")
        .append("        \"completed\",\n")
        .append("        state,\n")
        .append("        List.of(")
        .append(unresolved)
        .append("));\n")
        .append("  }\n")
        .append("}\n");

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/workflow/" + workflowImplementationName + ".java",
        builder.toString()
    );
  }

  private BundleFile buildActivitiesInterfaceFile(MigrationAnalysis analysis, List<ProcessElement> serviceTasks) {
    var packageName = javaBasePackage(analysis);
    var activitiesInterfaceName = workflowBaseName(analysis) + "Activities";
    var builder = new StringBuilder();
    builder.append("package ")
        .append(packageName)
        .append(".activity;\n\n")
        .append("import io.temporal.activity.ActivityInterface;\n")
        .append("import io.temporal.activity.ActivityMethod;\n")
        .append("import java.util.Map;\n\n")
        .append("@ActivityInterface\n")
        .append("public interface ")
        .append(activitiesInterfaceName)
        .append(" {\n");

    if (serviceTasks.isEmpty()) {
      builder.append("  // No service tasks were detected in the current process model.\n");
    } else {
      for (var element : serviceTasks) {
        builder.append("  @ActivityMethod\n")
            .append("  void ")
            .append(activityMethodNameForElement(element))
            .append("(Map<String, Object> state);\n\n");
      }
    }

    builder.append("}\n");

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/activity/" + activitiesInterfaceName + ".java",
        builder.toString()
    );
  }

  private BundleFile buildActivitiesImplementationFile(MigrationAnalysis analysis, List<ProcessElement> serviceTasks) {
    var packageName = javaBasePackage(analysis);
    var baseName = workflowBaseName(analysis);
    var activitiesInterfaceName = baseName + "Activities";
    var activitiesImplementationName = activitiesInterfaceName + "Impl";
    var builder = new StringBuilder();
    builder.append("package ")
        .append(packageName)
        .append(".activity;\n\n")
        .append("import java.util.Map;\n\n")
        .append("public class ")
        .append(activitiesImplementationName)
        .append(" implements ")
        .append(activitiesInterfaceName)
        .append(" {\n");

    if (serviceTasks.isEmpty()) {
      builder.append("  // No service tasks were generated for this process.\n");
    }

    for (var element : serviceTasks) {
      builder.append("  @Override\n")
          .append("  public void ")
          .append(activityMethodNameForElement(element))
          .append("(Map<String, Object> state) {\n")
          .append("    // TODO: port the Camunda implementation for \"")
          .append(element.name())
          .append("\".\n");
      var delegateClass = element.references().getOrDefault("delegateClass", "");
      if (!delegateClass.isBlank()) {
        builder.append("    // Source delegate: ").append(delegateClass).append("\n");
      }
      var delegateExpression = element.references().getOrDefault("delegateExpression", "");
      if (!delegateExpression.isBlank()) {
        builder.append("    // Source delegate expression: ").append(delegateExpression).append("\n");
      }
      builder.append("    // TODO: update state and invoke the migrated business logic.\n")
          .append("    if (state != null) {\n")
          .append("      state.put(\"lastCompletedActivity\", \"")
          .append(activityMethodNameForElement(element))
          .append("\");\n")
          .append("    }\n")
          .append("  }\n\n");
    }

    builder.append("}\n");

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/activity/" + activitiesImplementationName + ".java",
        builder.toString()
    );
  }

  private BundleFile buildWorkflowStarterFile(MigrationAnalysis analysis) {
    var packageName = javaBasePackage(analysis);
    var baseName = workflowBaseName(analysis);
    var workflowInterfaceName = baseName + "Workflow";
    var inputClassName = baseName + "Input";
    var content = """
        package %s.client;

        import io.temporal.client.WorkflowClient;
        import io.temporal.client.WorkflowOptions;
        import io.temporal.serviceclient.WorkflowServiceStubs;
        import java.util.HashMap;
        import %s.model.%s;
        import %s.workflow.%s;

        public final class Start%sWorkflow {
          private Start%sWorkflow() {
          }

          public static void main(String[] args) {
            WorkflowServiceStubs service = WorkflowServiceStubs.newServiceStubs();
            WorkflowClient client = WorkflowClient.newInstance(service);

            WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue("%s")
                .setWorkflowId("%s-" + System.currentTimeMillis())
                .build();

            %s workflow = client.newWorkflowStub(%s.class, options);
            workflow.run(new %s(new HashMap<>()));
          }
        }
        """.formatted(
        packageName,
        packageName,
        inputClassName,
        packageName,
        workflowInterfaceName,
        baseName,
        baseName,
        taskQueue(analysis),
        TextUtils.slugify(analysis.process().id()),
        workflowInterfaceName,
        workflowInterfaceName,
        inputClassName
    );

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/client/Start" + baseName + "Workflow.java",
        content
    );
  }

  private BundleFile buildWorkerBootstrapFile(MigrationAnalysis analysis) {
    var packageName = javaBasePackage(analysis);
    var baseName = workflowBaseName(analysis);
    var workflowImplementationName = baseName + "WorkflowImpl";
    var activitiesImplementationName = baseName + "ActivitiesImpl";
    var content = """
        package %s.worker;

        import io.temporal.client.WorkflowClient;
        import io.temporal.serviceclient.WorkflowServiceStubs;
        import io.temporal.worker.Worker;
        import io.temporal.worker.WorkerFactory;
        import %s.activity.%s;
        import %s.workflow.%s;

        public final class TemporalWorkerBootstrap {
          private TemporalWorkerBootstrap() {
          }

          public static void main(String[] args) throws InterruptedException {
            WorkflowServiceStubs service = WorkflowServiceStubs.newServiceStubs();
            WorkflowClient client = WorkflowClient.newInstance(service);

            WorkerFactory factory = WorkerFactory.newInstance(client);
            Worker worker = factory.newWorker("%s");
            worker.registerWorkflowImplementationTypes(%s.class);
            worker.registerActivitiesImplementations(new %s());

            factory.start();
            Thread.currentThread().join();
          }
        }
        """.formatted(
        packageName,
        packageName,
        activitiesImplementationName,
        packageName,
        workflowImplementationName,
        taskQueue(analysis),
        workflowImplementationName,
        activitiesImplementationName
    );

    return new BundleFile(
        "temporal/src/main/java/" + javaPackagePath(analysis) + "/worker/TemporalWorkerBootstrap.java",
        content
    );
  }

  private List<Map<String, Object>> buildTraceability(MigrationAnalysis analysis, List<BundleFile> generatedFiles) {
    var workflowFile = generatedFiles.stream()
        .map(BundleFile::path)
        .filter(path -> path.contains("/workflow/"))
        .findFirst()
        .orElse("");
    var activityFile = generatedFiles.stream()
        .map(BundleFile::path)
        .filter(path -> path.contains("/activity/"))
        .findFirst()
        .orElse("");
    var resolutionByElement = analysis.resolutionItems().stream()
        .collect(Collectors.toMap(ResolutionItem::sourceElementId, ResolutionItem::id, (left, right) -> left));

    return analysis.processModel().elements().stream()
        .map(element -> {
          Map<String, Object> payload = new LinkedHashMap<>();
          payload.put("sourceElementId", element.id());
          payload.put("sourceElementName", element.name());
          payload.put("sourceType", element.type());
          payload.put("conversion", element.classification());
          payload.put("resolutionItemId", resolutionByElement.getOrDefault(element.id(), ""));

          var artifacts = new ArrayList<String>();
          if (!workflowFile.isBlank()) {
            artifacts.add(workflowFile);
          }
          if ("serviceTask".equals(element.type()) && !activityFile.isBlank()) {
            artifacts.add(activityFile);
          }
          payload.put("generatedArtifacts", TextUtils.uniqueList(artifacts));
          return payload;
        })
        .toList();
  }

  private String workflowBaseName(MigrationAnalysis analysis) {
    return TextUtils.toPascalCase(analysis.process().name());
  }

  private String activityMethodNameForElement(ProcessElement element) {
    return TextUtils.toCamelCase(element.name().isBlank() ? element.id() : element.name());
  }

  private String javaBasePackage(MigrationAnalysis analysis) {
    return "com.example.temporalmigration." + javaPackageSegment(analysis.projectName());
  }

  private String javaPackagePath(MigrationAnalysis analysis) {
    return javaBasePackage(analysis).replace('.', '/');
  }

  private String javaPackageSegment(String value) {
    var normalized = TextUtils.slugify(value).replace("-", "");
    if (normalized.isBlank()) {
      return "generated";
    }
    if (!Character.isLetter(normalized.charAt(0))) {
      return "p" + normalized;
    }
    return normalized;
  }

  private String taskQueue(MigrationAnalysis analysis) {
    return TextUtils.slugify(analysis.process().name()) + "-queue";
  }

  private record GeneratedProject(List<BundleFile> files, List<Map<String, Object>> traceability) {
  }
}
