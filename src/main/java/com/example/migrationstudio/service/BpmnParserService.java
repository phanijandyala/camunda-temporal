package com.example.migrationstudio.service;

import com.example.migrationstudio.model.ProcessElement;
import com.example.migrationstudio.model.ProcessInfo;
import com.example.migrationstudio.model.ProcessModel;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

@Service
public class BpmnParserService {
  private static final Set<String> FLOW_NODE_TYPES = Set.of(
      "adHocSubProcess",
      "boundaryEvent",
      "businessRuleTask",
      "callActivity",
      "complexGateway",
      "endEvent",
      "eventBasedGateway",
      "exclusiveGateway",
      "inclusiveGateway",
      "intermediateCatchEvent",
      "intermediateThrowEvent",
      "manualTask",
      "parallelGateway",
      "receiveTask",
      "scriptTask",
      "sendTask",
      "serviceTask",
      "startEvent",
      "subProcess",
      "task",
      "transaction",
      "userTask"
  );

  private static final Set<String> SUPPORTED_TYPES = Set.of(
      "boundaryEvent",
      "endEvent",
      "exclusiveGateway",
      "intermediateCatchEvent",
      "parallelGateway",
      "serviceTask",
      "startEvent",
      "subProcess",
      "userTask"
  );

  private static final Set<String> PARTIAL_TYPES = Set.of(
      "businessRuleTask",
      "receiveTask",
      "sendTask",
      "task"
  );

  private static final Set<String> UNSUPPORTED_TYPES = Set.of(
      "adHocSubProcess",
      "callActivity",
      "complexGateway",
      "eventBasedGateway",
      "inclusiveGateway",
      "intermediateThrowEvent",
      "manualTask",
      "scriptTask",
      "transaction"
  );

  public ProcessModel parse(String bpmnXml) {
    if (bpmnXml == null || bpmnXml.isBlank()) {
      throw new IllegalArgumentException("Upload BPMN XML before running the migration assessment.");
    }

    Document document = parseDocument(bpmnXml);
    Element processElement = firstElement(document, "process");
    var processInfo = new ProcessInfo(
        processElement != null ? attribute(processElement, "id", "Process") : "Process",
        processElement != null ? attribute(processElement, "name", "Imported process") : "Imported process"
    );

    var counts = new LinkedHashMap<String, Integer>();
    var featureCounts = new LinkedHashMap<String, Integer>();
    featureCounts.put("callActivities", 0);
    featureCounts.put("compensation", 0);
    featureCounts.put("engineExtensions", 0);
    featureCounts.put("messageEvents", 0);
    featureCounts.put("multiInstance", 0);
    featureCounts.put("signalEvents", 0);
    featureCounts.put("timerEvents", 0);

    var delegates = new LinkedHashSet<String>();
    var forms = new LinkedHashSet<String>();
    var decisionRefs = new LinkedHashSet<String>();
    var connectors = new LinkedHashSet<String>();
    var calledElements = new LinkedHashSet<String>();
    var topics = new LinkedHashSet<String>();
    var collectedElements = new ArrayList<ProcessElement>();

    NodeList nodes = document.getElementsByTagName("*");
    for (int i = 0; i < nodes.getLength(); i++) {
      Node node = nodes.item(i);
      if (node.getNodeType() != Node.ELEMENT_NODE) {
        continue;
      }

      Element element = (Element) node;
      String localName = localName(element);
      if (!FLOW_NODE_TYPES.contains(localName)) {
        if ("timerEventDefinition".equals(localName)) {
          increment(featureCounts, "timerEvents");
        } else if ("messageEventDefinition".equals(localName)) {
          increment(featureCounts, "messageEvents");
        } else if ("signalEventDefinition".equals(localName)) {
          increment(featureCounts, "signalEvents");
        } else if ("compensateEventDefinition".equals(localName)) {
          increment(featureCounts, "compensation");
        }
        continue;
      }

      boolean hasTimer = hasDescendant(element, "timerEventDefinition");
      boolean hasMultiInstance = hasDescendant(element, "multiInstanceLoopCharacteristics");
      String classification = classify(localName, hasTimer, hasMultiInstance);
      Map<String, String> attributes = summarizeAttributes(element);
      Map<String, String> references = buildReferences(element);

      increment(counts, localName);

      if (hasTimer) {
        increment(featureCounts, "timerEvents");
      }
      if (hasMultiInstance) {
        increment(featureCounts, "multiInstance");
      }
      if ("callActivity".equals(localName)) {
        increment(featureCounts, "callActivities");
      }
      if (references.get("delegateClass").length() > 0
          || references.get("delegateExpression").length() > 0
          || references.get("topic").length() > 0
          || references.get("connectorId").length() > 0) {
        increment(featureCounts, "engineExtensions");
      }

      addIfPresent(delegates, references.get("delegateClass"));
      addIfPresent(delegates, references.get("delegateExpression"));
      addIfPresent(forms, references.get("formKey"));
      addIfPresent(decisionRefs, references.get("decisionRef"));
      addIfPresent(connectors, references.get("connectorId"));
      addIfPresent(calledElements, references.get("calledElement"));
      addIfPresent(topics, references.get("topic"));

      collectedElements.add(new ProcessElement(
          attribute(element, "id", localName + "_" + (collectedElements.size() + 1)),
          attribute(element, "name", attribute(element, "id", localName)),
          localName,
          classification,
          hasTimer,
          hasMultiInstance,
          attributes,
          references
      ));
    }

    long supported = collectedElements.stream().filter(item -> "supported".equals(item.classification())).count();
    long partial = collectedElements.stream().filter(item -> "partial".equals(item.classification())).count();
    long unsupported = collectedElements.stream().filter(item -> "unsupported".equals(item.classification())).count();

    Map<String, Integer> rawStats = Map.of(
        "totalFlowNodes", collectedElements.size(),
        "supportedFlowNodes", (int) supported,
        "partialFlowNodes", (int) partial,
        "unsupportedFlowNodes", (int) unsupported
    );

    Map<String, List<String>> dependencies = Map.of(
        "delegates", TextUtils.uniqueList(delegates),
        "forms", TextUtils.uniqueList(forms),
        "decisionRefs", TextUtils.uniqueList(decisionRefs),
        "connectors", TextUtils.uniqueList(connectors),
        "calledElements", TextUtils.uniqueList(calledElements),
        "topics", TextUtils.uniqueList(topics)
    );

    return new ProcessModel(
        processInfo,
        List.copyOf(collectedElements),
        Map.copyOf(counts),
        rawStats,
        Map.copyOf(featureCounts),
        dependencies
    );
  }

  private Document parseDocument(String bpmnXml) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      return factory.newDocumentBuilder().parse(new InputSource(new StringReader(bpmnXml)));
    } catch (Exception exception) {
      throw new IllegalArgumentException("The BPMN input could not be parsed as XML: " + exception.getMessage(), exception);
    }
  }

  private Element firstElement(Document document, String localName) {
    NodeList nodes = document.getElementsByTagNameNS("*", localName);
    if (nodes.getLength() > 0) {
      return (Element) nodes.item(0);
    }
    return null;
  }

  private String classify(String type, boolean hasTimer, boolean hasMultiInstance) {
    if (hasMultiInstance) {
      return "partial";
    }
    if ("boundaryEvent".equals(type) || "intermediateCatchEvent".equals(type)) {
      return hasTimer ? "supported" : "partial";
    }
    if (UNSUPPORTED_TYPES.contains(type)) {
      return "unsupported";
    }
    if (PARTIAL_TYPES.contains(type)) {
      return "partial";
    }
    if (SUPPORTED_TYPES.contains(type)) {
      return "supported";
    }
    return "partial";
  }

  private boolean hasDescendant(Element element, String localName) {
    NodeList children = element.getElementsByTagNameNS("*", localName);
    return children.getLength() > 0;
  }

  private String findText(Element element, String localName) {
    NodeList children = element.getElementsByTagNameNS("*", localName);
    if (children.getLength() == 0) {
      return "";
    }
    return children.item(0).getTextContent().trim();
  }

  private Map<String, String> summarizeAttributes(Element element) {
    var values = new LinkedHashMap<String, String>();
    for (var key : List.of(
        "camunda:class",
        "camunda:delegateExpression",
        "camunda:decisionRef",
        "camunda:formKey",
        "camunda:topic",
        "camunda:type",
        "calledElement",
        "id",
        "name"
    )) {
      var value = attribute(element, key, "");
      if (!value.isBlank()) {
        values.put(key, value);
      }
    }
    return Map.copyOf(values);
  }

  private Map<String, String> buildReferences(Element element) {
    var values = new LinkedHashMap<String, String>();
    values.put("calledElement", attribute(element, "calledElement", ""));
    values.put("connectorId", attribute(element, "camunda:connectorId", ""));
    values.put("decisionRef", attribute(element, "camunda:decisionRef", ""));
    values.put("delegateClass", attribute(element, "camunda:class", ""));
    values.put("delegateExpression", attribute(element, "camunda:delegateExpression", ""));
    values.put("formKey", attribute(element, "camunda:formKey", ""));
    values.put("taskType", attribute(element, "camunda:type", ""));
    values.put("timeExpression", firstNonBlank(
        findText(element, "timeDuration"),
        findText(element, "timeCycle"),
        findText(element, "timeDate")
    ));
    values.put("topic", attribute(element, "camunda:topic", ""));
    values.put("expression", attribute(element, "camunda:expression", ""));
    values.put("scriptFormat", attribute(element, "scriptFormat", ""));
    values.put("assignee", attribute(element, "camunda:assignee", ""));
    return Map.copyOf(values);
  }

  private String firstNonBlank(String... values) {
    for (var value : values) {
      if (value != null && !value.isBlank()) {
        return value.trim();
      }
    }
    return "";
  }

  private String localName(Element element) {
    if (element.getLocalName() != null) {
      return element.getLocalName();
    }
    return TextUtils.stripNamespace(element.getTagName());
  }

  private String attribute(Element element, String name, String fallback) {
    if (element.hasAttribute(name)) {
      return element.getAttribute(name);
    }

    NamedNodeMap attributes = element.getAttributes();
    for (int i = 0; i < attributes.getLength(); i++) {
      Node attribute = attributes.item(i);
      if (name.equals(attribute.getNodeName())
          || name.equals(TextUtils.stripNamespace(attribute.getNodeName()))) {
        return attribute.getNodeValue();
      }
    }

    return fallback;
  }

  private void addIfPresent(Set<String> values, String value) {
    if (value != null && !value.isBlank()) {
      values.add(value);
    }
  }

  private void increment(Map<String, Integer> values, String key) {
    values.put(key, values.getOrDefault(key, 0) + 1);
  }
}

