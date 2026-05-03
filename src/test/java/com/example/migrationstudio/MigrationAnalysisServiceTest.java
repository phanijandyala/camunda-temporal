package com.example.migrationstudio;

import com.example.migrationstudio.model.MigrationRequest;
import com.example.migrationstudio.service.BpmnParserService;
import com.example.migrationstudio.service.BundleService;
import com.example.migrationstudio.service.CodeContextAnalyzer;
import com.example.migrationstudio.service.MigrationAnalysisService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationAnalysisServiceTest {

  @Test
  void buildsAnalysisAndBundleForCamundaInput() {
    var request = new MigrationRequest(
        "Claims pilot",
        "camunda",
        """
            <?xml version="1.0" encoding="UTF-8"?>
            <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
              xmlns:camunda="http://camunda.org/schema/1.0/bpmn">
              <bpmn:process id="ClaimsProcess" name="Claims process" isExecutable="true">
                <bpmn:startEvent id="StartEvent_1" name="Claim received" />
                <bpmn:serviceTask id="Task_Validate" name="Validate claim" camunda:class="com.acme.ValidateClaimDelegate" />
                <bpmn:userTask id="Task_Approve" name="Approve claim" camunda:formKey="claim-approval" />
                <bpmn:scriptTask id="Task_LegacyScript" name="Legacy script" scriptFormat="groovy" />
                <bpmn:endEvent id="EndEvent_1" name="Claim completed" />
              </bpmn:process>
            </bpmn:definitions>
            """,
        """
            package com.acme;

            public class ValidateClaimDelegate implements JavaDelegate {
              public void execute() {}
            }
            """
    );

    var analysisService = new MigrationAnalysisService(new BpmnParserService(), new CodeContextAnalyzer());
    var bundleService = new BundleService(new ObjectMapper());

    var analysis = analysisService.analyze(request);
    var bundle = bundleService.buildBundle(analysis);

    assertTrue(analysis.score().automationScore() > 0);
    assertFalse(analysis.findings().isEmpty());
    assertTrue("temporal-java".equals(analysis.targetSdk()));
    assertTrue(bundle.files().stream().anyMatch(file -> file.path().contains("/workflow/") && file.path().endsWith(".java")));
    assertTrue(bundle.files().stream().anyMatch(file -> file.path().equals("temporal/pom.xml")));
    assertTrue(bundle.files().stream().anyMatch(file -> file.path().equals("migration/assessment.json")));
  }
}
