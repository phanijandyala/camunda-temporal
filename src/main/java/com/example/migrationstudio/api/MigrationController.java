package com.example.migrationstudio.api;

import com.example.migrationstudio.model.AnalysisEnvelope;
import com.example.migrationstudio.model.AnalysisResponse;
import com.example.migrationstudio.model.BundleResponse;
import com.example.migrationstudio.model.GitExportRequest;
import com.example.migrationstudio.model.GitExportResponse;
import com.example.migrationstudio.model.MigrationRequest;
import com.example.migrationstudio.model.ProjectDiscoveryResponse;
import com.example.migrationstudio.service.BundleService;
import com.example.migrationstudio.service.GitExportService;
import com.example.migrationstudio.service.MigrationAnalysisService;
import com.example.migrationstudio.service.ProjectDiscoveryService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class MigrationController {
  private final MigrationAnalysisService analysisService;
  private final BundleService bundleService;
  private final GitExportService gitExportService;
  private final ProjectDiscoveryService projectDiscoveryService;

  public MigrationController(
      MigrationAnalysisService analysisService,
      BundleService bundleService,
      GitExportService gitExportService,
      ProjectDiscoveryService projectDiscoveryService
  ) {
    this.analysisService = analysisService;
    this.bundleService = bundleService;
    this.gitExportService = gitExportService;
    this.projectDiscoveryService = projectDiscoveryService;
  }

  @PostMapping(value = "/discover-project", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ProjectDiscoveryResponse discoverProject(
      @RequestParam(value = "projectName", required = false) String projectName,
      @RequestParam(value = "engine", required = false) String engine,
      @RequestParam("archive") MultipartFile archive
  ) {
    return new ProjectDiscoveryResponse(projectDiscoveryService.discover(projectName, engine, archive));
  }

  @PostMapping("/analyze")
  public AnalysisResponse analyze(@RequestBody MigrationRequest request) {
    var analysis = analysisService.analyze(request);
    var bundle = bundleService.buildBundle(analysis);
    return new AnalysisResponse(analysis, bundle);
  }

  @PostMapping("/bundle")
  public BundleResponse bundle(@RequestBody AnalysisEnvelope envelope) {
    var analysis = analysisService.requireAnalysis(envelope);
    return new BundleResponse(bundleService.buildBundle(analysis));
  }

  @PostMapping("/download")
  public ResponseEntity<byte[]> download(@RequestBody AnalysisEnvelope envelope) {
    var analysis = analysisService.requireAnalysis(envelope);
    var bundle = bundleService.buildBundle(analysis);
    var archive = bundleService.createArchive(bundle);

    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + archive.fileName() + "\"")
        .contentType(MediaType.parseMediaType("application/zip"))
        .body(archive.bytes());
  }

  @PostMapping("/git-export")
  public GitExportResponse gitExport(@RequestBody GitExportRequest request) {
    if (request == null || request.analysis() == null) {
      throw new IllegalArgumentException("A migration analysis payload is required.");
    }

    var bundle = bundleService.buildBundle(request.analysis());
    var result = gitExportService.exportBundle(bundle, request);
    return new GitExportResponse(result);
  }
}
