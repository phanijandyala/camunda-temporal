package com.example.migrationstudio;

import com.example.migrationstudio.service.BpmnParserService;
import com.example.migrationstudio.service.ProjectDiscoveryService;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectDiscoveryServiceTest {

  @Test
  void discoversProcessesAndCodeFromZipArchive() throws Exception {
    var zipBytes = buildArchive();
    var archive = new MockMultipartFile("archive", "claims-project.zip", "application/zip", zipBytes);
    var discoveryService = new ProjectDiscoveryService(new BpmnParserService());

    var discovery = discoveryService.discover("", "camunda", archive);

    assertEquals("Claims Project", discovery.projectName());
    assertEquals(1, discovery.processes().size());
    assertEquals("ClaimsProcess", discovery.processes().get(0).processId());
    assertEquals("processes/claims.bpmn", discovery.processes().get(0).sourcePath());
    assertTrue(discovery.codeFileCount() >= 1);
    assertTrue(discovery.detectedLanguages().contains("java"));
    assertTrue(discovery.codeContext().contains("ValidateClaimDelegate"));
    assertFalse(discovery.processes().get(0).bpmnXml().isBlank());
  }

  private byte[] buildArchive() throws Exception {
    try (var output = new ByteArrayOutputStream();
         var zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
      writeEntry(zip, "processes/claims.bpmn", """
          <?xml version="1.0" encoding="UTF-8"?>
          <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
            xmlns:camunda="http://camunda.org/schema/1.0/bpmn">
            <bpmn:process id="ClaimsProcess" name="Claims process" isExecutable="true">
              <bpmn:startEvent id="StartEvent_1" name="Claim received" />
              <bpmn:serviceTask id="Task_Validate" name="Validate claim" camunda:class="com.acme.ValidateClaimDelegate" />
              <bpmn:endEvent id="EndEvent_1" name="Claim completed" />
            </bpmn:process>
          </bpmn:definitions>
          """);
      writeEntry(zip, "src/main/java/com/acme/ValidateClaimDelegate.java", """
          package com.acme;

          public class ValidateClaimDelegate {
          }
          """);
      writeEntry(zip, "pom.xml", """
          <project>
            <groupId>com.acme</groupId>
            <artifactId>claims-project</artifactId>
          </project>
          """);
      zip.finish();
      return output.toByteArray();
    }
  }

  private void writeEntry(ZipOutputStream zip, String path, String content) throws Exception {
    zip.putNextEntry(new ZipEntry(path));
    zip.write(content.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }
}
