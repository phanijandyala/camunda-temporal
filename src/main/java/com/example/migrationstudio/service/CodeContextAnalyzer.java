package com.example.migrationstudio.service;

import com.example.migrationstudio.model.CodeAnalysis;
import com.example.migrationstudio.model.CodeLink;
import com.example.migrationstudio.model.ProcessElement;
import com.example.migrationstudio.model.ProcessModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class CodeContextAnalyzer {
  private static final Map<String, List<Pattern>> SIGNAL_PATTERNS = Map.of(
      "auth", List.of(
          Pattern.compile("OAuth", Pattern.CASE_INSENSITIVE),
          Pattern.compile("Bearer", Pattern.CASE_INSENSITIVE),
          Pattern.compile("Keycloak", Pattern.CASE_INSENSITIVE),
          Pattern.compile("JWT", Pattern.CASE_INSENSITIVE)
      ),
      "database", List.of(
          Pattern.compile("JdbcTemplate", Pattern.CASE_INSENSITIVE),
          Pattern.compile("EntityManager", Pattern.CASE_INSENSITIVE),
          Pattern.compile("\\bRepository\\b", Pattern.CASE_INSENSITIVE),
          Pattern.compile("\\bSELECT\\b", Pattern.CASE_INSENSITIVE)
      ),
      "files", List.of(
          Pattern.compile("\\bS3\\b", Pattern.CASE_INSENSITIVE),
          Pattern.compile("BlobService", Pattern.CASE_INSENSITIVE),
          Pattern.compile("FileInputStream", Pattern.CASE_INSENSITIVE),
          Pattern.compile("\\bfs\\.", Pattern.CASE_INSENSITIVE)
      ),
      "messaging", List.of(
          Pattern.compile("\\bKafka\\b", Pattern.CASE_INSENSITIVE),
          Pattern.compile("Rabbit", Pattern.CASE_INSENSITIVE),
          Pattern.compile("\\bSQS\\b", Pattern.CASE_INSENSITIVE),
          Pattern.compile("\\bJmsTemplate\\b", Pattern.CASE_INSENSITIVE)
      ),
      "rest", List.of(
          Pattern.compile("RestTemplate", Pattern.CASE_INSENSITIVE),
          Pattern.compile("WebClient", Pattern.CASE_INSENSITIVE),
          Pattern.compile("FeignClient", Pattern.CASE_INSENSITIVE),
          Pattern.compile("\\bfetch\\(", Pattern.CASE_INSENSITIVE),
          Pattern.compile("\\baxios\\b", Pattern.CASE_INSENSITIVE),
          Pattern.compile("HttpClient", Pattern.CASE_INSENSITIVE)
      )
  );

  public CodeAnalysis analyze(String codeContext, ProcessModel processModel) {
    var text = codeContext == null ? "" : codeContext.trim();
    if (text.isBlank()) {
      return new CodeAnalysis(
          false,
          18,
          List.of("No application code or delegate context was uploaded."),
          Map.of(
              "auth", 0,
              "database", 0,
              "files", 0,
              "messaging", 0,
              "rest", 0,
              "total", 0
          ),
          List.of(),
          0,
          0,
          List.of()
      );
    }

    int lineCount = text.split("\\R").length;
    var links = new ArrayList<CodeLink>();
    for (var element : processModel.elements()) {
      var tokens = referenceTokens(element);
      if (tokens.isEmpty()) {
        continue;
      }
      var matchedToken = findMatch(text, tokens);
      links.add(new CodeLink(
          element.id(),
          element.name(),
          matchedToken != null,
          matchedToken == null ? "" : matchedToken,
          tokens,
          element.type()
      ));
    }

    long matchedCount = links.stream().filter(CodeLink::matched).count();
    int linkCoverage = links.isEmpty() ? 100 : Math.toIntExact(Math.round((matchedCount * 100.0) / links.size()));

    var integrationSignals = new LinkedHashMap<String, Integer>();
    int totalSignals = 0;
    for (var entry : SIGNAL_PATTERNS.entrySet()) {
      int count = countMatches(text, entry.getValue());
      integrationSignals.put(entry.getKey(), count);
      totalSignals += count;
    }
    integrationSignals.put("total", totalSignals);

    var languageHints = detectLanguageHints(text);
    int unresolvedLinks = (int) links.stream().filter(link -> !link.matched()).count();
    int complexityScore = TextUtils.clamp(
        24
            + Math.min(20, (lineCount / 120) * 4)
            + totalSignals * 4
            + unresolvedLinks * 7
            + processModel.features().getOrDefault("multiInstance", 0) * 5,
        10,
        96
    );

    var hotspots = new ArrayList<String>();
    if (links.stream().anyMatch(link -> !link.matched())) {
      hotspots.add("Some BPMN-linked delegates or connectors could not be matched in the uploaded code context.");
    }
    if (integrationSignals.getOrDefault("rest", 0) > 0) {
      hotspots.add("External REST dependencies will need explicit Temporal activity boundaries and retry policy review.");
    }
    if (integrationSignals.getOrDefault("messaging", 0) > 0) {
      hotspots.add("Messaging integration points may require idempotency and delivery guarantee review during migration.");
    }
    if (integrationSignals.getOrDefault("database", 0) > 0) {
      hotspots.add("Database calls are present; transaction boundaries and replay safety need manual validation.");
    }

    return new CodeAnalysis(
        true,
        complexityScore,
        TextUtils.uniqueList(hotspots),
        Map.copyOf(integrationSignals),
        detectLanguageHints(text),
        lineCount,
        linkCoverage,
        List.copyOf(links)
    );
  }

  private List<String> detectLanguageHints(String text) {
    var hints = new ArrayList<String>();
    if (Pattern.compile("implements\\s+JavaDelegate|package\\s+[\\w.]+;|@Component|public\\s+class", Pattern.CASE_INSENSITIVE)
        .matcher(text)
        .find()) {
      hints.add("java");
    }
    if (Pattern.compile("export\\s+(async\\s+)?function|interface\\s+\\w+|type\\s+\\w+\\s*=|from\\s+['\"]", Pattern.CASE_INSENSITIVE)
        .matcher(text)
        .find()) {
      hints.add("typescript");
    }
    if (Pattern.compile("module\\.exports|require\\(|function\\s+\\w+\\s*\\(", Pattern.CASE_INSENSITIVE)
        .matcher(text)
        .find()) {
      hints.add("javascript");
    }
    if (Pattern.compile("@FeignClient|RestController|SpringBootApplication", Pattern.CASE_INSENSITIVE)
        .matcher(text)
        .find()) {
      hints.add("spring");
    }
    return TextUtils.uniqueList(hints);
  }

  private int countMatches(String text, List<Pattern> patterns) {
    int total = 0;
    for (var pattern : patterns) {
      var matcher = pattern.matcher(text);
      while (matcher.find()) {
        total += 1;
      }
    }
    return total;
  }

  private List<String> referenceTokens(ProcessElement element) {
    var references = element.references();
    var tokens = new ArrayList<String>();

    addToken(tokens, references.get("delegateClass"));
    addToken(tokens, TextUtils.lastSegment(references.get("delegateClass")));
    addToken(tokens, references.get("delegateExpression"));
    addToken(tokens, sanitizeExpression(references.get("delegateExpression")));
    addToken(tokens, references.get("calledElement"));
    addToken(tokens, references.get("connectorId"));
    addToken(tokens, references.get("decisionRef"));
    addToken(tokens, references.get("topic"));
    if (!element.name().equals(element.id())) {
      addToken(tokens, element.name());
    }

    return TextUtils.uniqueList(tokens);
  }

  private String sanitizeExpression(String expression) {
    if (expression == null) {
      return "";
    }
    return expression.replaceAll("[${}\\s]", "");
  }

  private void addToken(List<String> tokens, String token) {
    if (token != null && !token.isBlank() && token.length() > 2) {
      tokens.add(token);
    }
  }

  private String findMatch(String text, List<String> tokens) {
    for (var token : tokens) {
      var pattern = Pattern.compile("\\b" + Pattern.quote(token) + "\\b", Pattern.CASE_INSENSITIVE);
      if (pattern.matcher(text).find()) {
        return token;
      }
    }
    return null;
  }
}

