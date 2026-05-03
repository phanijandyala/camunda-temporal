package com.example.migrationstudio.service;

import com.example.migrationstudio.model.DiscoveredProcess;
import com.example.migrationstudio.model.ProjectDiscovery;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ProjectDiscoveryService {
  private static final int MAX_ENTRY_BYTES = 600_000;
  private static final int MAX_CODE_CONTEXT_CHARS = 220_000;
  private static final Set<String> CODE_SUFFIXES = Set.of(
      ".java",
      ".groovy",
      ".js",
      ".jsx",
      ".kt",
      ".kts",
      ".ts",
      ".tsx"
  );
  private static final Set<String> CONFIG_SUFFIXES = Set.of(
      ".bpmn",
      ".dmn",
      ".form",
      ".json",
      ".md",
      ".properties",
      ".txt",
      ".xml",
      ".yaml",
      ".yml"
  );
  private static final Set<String> BUILD_FILE_NAMES = Set.of(
      "application.properties",
      "application.yaml",
      "application.yml",
      "build.gradle",
      "build.gradle.kts",
      "pom.xml",
      "settings.gradle",
      "settings.gradle.kts"
  );

  private final BpmnParserService parserService;

  public ProjectDiscoveryService(BpmnParserService parserService) {
    this.parserService = parserService;
  }

  public ProjectDiscovery discover(String requestedProjectName, String requestedEngine, MultipartFile archive) {
    if (archive == null || archive.isEmpty()) {
      throw new IllegalArgumentException("Upload a project ZIP archive before scanning for BPMN and code.");
    }

    var detectedLanguages = new LinkedHashSet<String>();
    var notes = new ArrayList<String>();
    var discoveredProcesses = new ArrayList<DiscoveredProcess>();
    var codeContext = new StringBuilder();

    int archiveEntryCount = 0;
    int bpmnFileCount = 0;
    int codeFileCount = 0;
    int configFileCount = 0;
    boolean codeContextTruncated = false;

    try (var zip = new ZipInputStream(archive.getInputStream(), StandardCharsets.UTF_8)) {
      for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        if (entry.isDirectory()) {
          continue;
        }

        archiveEntryCount += 1;
        var sourcePath = normalizeEntryPath(entry.getName());
        if (!shouldInspectText(sourcePath)) {
          continue;
        }

        var entryContent = readEntry(zip);
        if (entryContent.truncated()) {
          notes.add("Truncated " + sourcePath + " at 600 KB during scan.");
        }

        if (looksLikeBpmn(sourcePath, entryContent.text())) {
          try {
            var processModel = parserService.parse(entryContent.text());
            discoveredProcesses.add(new DiscoveredProcess(
                sourcePath + "#" + processModel.process().id(),
                processModel.process().id(),
                processModel.process().name(),
                sourcePath,
                entryContent.text(),
                processModel.rawStats().getOrDefault("totalFlowNodes", 0),
                processModel.rawStats().getOrDefault("supportedFlowNodes", 0),
                processModel.rawStats().getOrDefault("partialFlowNodes", 0),
                processModel.rawStats().getOrDefault("unsupportedFlowNodes", 0),
                processModel.dependencies().getOrDefault("delegates", List.of()),
                processModel.dependencies().getOrDefault("forms", List.of()),
                processModel.dependencies().getOrDefault("decisionRefs", List.of()),
                processModel.dependencies().getOrDefault("calledElements", List.of())
            ));
            bpmnFileCount += 1;
          } catch (IllegalArgumentException exception) {
            notes.add("Skipped invalid BPMN file " + sourcePath + ".");
          }
          continue;
        }

        if (isCodeFile(sourcePath)) {
          codeFileCount += 1;
        } else {
          configFileCount += 1;
        }

        detectLanguageHints(sourcePath, detectedLanguages);
        if (!codeContextTruncated) {
          codeContextTruncated = appendCodeContext(codeContext, sourcePath, entryContent.text());
        }
      }
    } catch (IllegalArgumentException exception) {
      throw exception;
    } catch (Exception exception) {
      throw new IllegalArgumentException("The uploaded archive could not be scanned: " + exception.getMessage(), exception);
    }

    if (discoveredProcesses.isEmpty()) {
      throw new IllegalArgumentException("No BPMN process definitions were discovered in the uploaded ZIP archive.");
    }

    if (codeFileCount == 0 && configFileCount == 0) {
      notes.add("No code or config files were discovered alongside the BPMN definitions.");
    }
    if (codeContextTruncated) {
      notes.add("The aggregated code context was truncated to keep the assessment payload responsive.");
    }

    var archiveName = archive.getOriginalFilename() == null || archive.getOriginalFilename().isBlank()
        ? "uploaded-project.zip"
        : archive.getOriginalFilename();
    var projectName = requestedProjectName == null || requestedProjectName.isBlank()
        ? TextUtils.toPascalCase(stripZipExtension(archiveName)).replaceAll("([a-z])([A-Z])", "$1 $2").trim()
        : requestedProjectName.trim();
    var engine = requestedEngine == null || requestedEngine.isBlank() ? "camunda" : requestedEngine.trim();

    return new ProjectDiscovery(
        projectName,
        engine,
        archiveName,
        archiveEntryCount,
        bpmnFileCount,
        codeFileCount,
        configFileCount,
        codeContextTruncated,
        TextUtils.uniqueList(detectedLanguages),
        List.copyOf(notes),
        codeContext.toString(),
        List.copyOf(discoveredProcesses)
    );
  }

  private boolean shouldInspectText(String sourcePath) {
    return looksLikeBuildFile(sourcePath)
        || hasSuffix(sourcePath, CODE_SUFFIXES)
        || hasSuffix(sourcePath, CONFIG_SUFFIXES)
        || sourcePath.toLowerCase(Locale.ROOT).endsWith(".bpmn20.xml");
  }

  private boolean looksLikeBpmn(String sourcePath, String content) {
    var normalizedPath = sourcePath.toLowerCase(Locale.ROOT);
    if (normalizedPath.endsWith(".bpmn") || normalizedPath.endsWith(".bpmn20.xml")) {
      return true;
    }
    return content.contains("http://www.omg.org/spec/BPMN/20100524/MODEL")
        || content.contains("<bpmn:definitions");
  }

  private boolean isCodeFile(String sourcePath) {
    return hasSuffix(sourcePath, CODE_SUFFIXES);
  }

  private boolean looksLikeBuildFile(String sourcePath) {
    var normalizedPath = sourcePath.toLowerCase(Locale.ROOT);
    var fileNameIndex = normalizedPath.lastIndexOf('/');
    var fileName = fileNameIndex >= 0 ? normalizedPath.substring(fileNameIndex + 1) : normalizedPath;
    return BUILD_FILE_NAMES.contains(fileName);
  }

  private boolean hasSuffix(String sourcePath, Set<String> suffixes) {
    var normalizedPath = sourcePath.toLowerCase(Locale.ROOT);
    for (var suffix : suffixes) {
      if (normalizedPath.endsWith(suffix)) {
        return true;
      }
    }
    return false;
  }

  private void detectLanguageHints(String sourcePath, Set<String> detectedLanguages) {
    var normalizedPath = sourcePath.toLowerCase(Locale.ROOT);
    if (normalizedPath.endsWith(".java")) {
      detectedLanguages.add("java");
    } else if (normalizedPath.endsWith(".kt") || normalizedPath.endsWith(".kts")) {
      detectedLanguages.add("kotlin");
    } else if (normalizedPath.endsWith(".groovy") || normalizedPath.contains("gradle")) {
      detectedLanguages.add("groovy");
    } else if (normalizedPath.endsWith(".ts") || normalizedPath.endsWith(".tsx")) {
      detectedLanguages.add("typescript");
    } else if (normalizedPath.endsWith(".js") || normalizedPath.endsWith(".jsx")) {
      detectedLanguages.add("javascript");
    } else if (normalizedPath.endsWith(".xml") || normalizedPath.endsWith(".bpmn") || normalizedPath.endsWith(".dmn")) {
      detectedLanguages.add("xml");
    } else if (normalizedPath.endsWith(".yaml") || normalizedPath.endsWith(".yml")) {
      detectedLanguages.add("yaml");
    } else if (normalizedPath.endsWith(".json")) {
      detectedLanguages.add("json");
    } else if (normalizedPath.endsWith(".properties")) {
      detectedLanguages.add("properties");
    }
  }

  private boolean appendCodeContext(StringBuilder codeContext, String sourcePath, String content) {
    var header = "\n// File: " + sourcePath + "\n";
    if (codeContext.length() >= MAX_CODE_CONTEXT_CHARS) {
      return true;
    }

    int remaining = MAX_CODE_CONTEXT_CHARS - codeContext.length();
    if (header.length() >= remaining) {
      codeContext.append(header, 0, remaining);
      return true;
    }

    codeContext.append(header);
    remaining = MAX_CODE_CONTEXT_CHARS - codeContext.length();
    if (content.length() > remaining) {
      codeContext.append(content, 0, remaining);
      return true;
    }

    codeContext.append(content).append('\n');
    return false;
  }

  private EntryContent readEntry(ZipInputStream zip) throws Exception {
    var output = new ByteArrayOutputStream();
    var buffer = new byte[8192];
    int read;
    int total = 0;
    boolean truncated = false;

    while ((read = zip.read(buffer)) != -1) {
      if (total < MAX_ENTRY_BYTES) {
        int allowed = Math.min(read, MAX_ENTRY_BYTES - total);
        if (allowed > 0) {
          output.write(buffer, 0, allowed);
          total += allowed;
        }
        if (allowed < read) {
          truncated = true;
        }
      } else {
        truncated = true;
      }
    }

    return new EntryContent(output.toString(StandardCharsets.UTF_8), truncated);
  }

  private String normalizeEntryPath(String path) {
    return path.replace('\\', '/').replaceAll("^/+", "");
  }

  private String stripZipExtension(String value) {
    return value.replaceFirst("(?i)\\.zip$", "");
  }

  private record EntryContent(String text, boolean truncated) {
  }
}
