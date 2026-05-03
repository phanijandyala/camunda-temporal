const sampleBpmn = `<?xml version="1.0" encoding="UTF-8"?>
<bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
  xmlns:camunda="http://camunda.org/schema/1.0/bpmn"
  id="Definitions_1"
  targetNamespace="http://example.com/temporal">
  <bpmn:process id="OrderOrchestration" name="Order orchestration" isExecutable="true">
    <bpmn:startEvent id="StartEvent_OrderPlaced" name="Order placed" />
    <bpmn:serviceTask id="Task_ValidateOrder" name="Validate order" camunda:class="com.acme.order.ValidateOrderDelegate" />
    <bpmn:userTask id="Task_ManagerApproval" name="Manager approval" camunda:formKey="order-approval" />
    <bpmn:exclusiveGateway id="Gateway_Approved" name="Approved?" />
    <bpmn:serviceTask id="Task_ReserveInventory" name="Reserve inventory" camunda:delegateExpression="\${inventoryDelegate}" />
    <bpmn:boundaryEvent id="Timer_PaymentExpiry" name="Payment expiry">
      <bpmn:timerEventDefinition>
        <bpmn:timeDuration>PT2H</bpmn:timeDuration>
      </bpmn:timerEventDefinition>
    </bpmn:boundaryEvent>
    <bpmn:scriptTask id="Task_AdjustLegacyAudit" name="Adjust legacy audit" scriptFormat="groovy" />
    <bpmn:endEvent id="EndEvent_OrderCompleted" name="Order completed" />
  </bpmn:process>
</bpmn:definitions>`;

const sampleCodeContext = `package com.acme.order;

import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.jdbc.core.JdbcTemplate;

@Component
public class ValidateOrderDelegate implements JavaDelegate {
  private final WebClient webClient;
  private final JdbcTemplate jdbcTemplate;

  public void execute() {
    webClient.post().uri("/orders/validate");
    jdbcTemplate.update("UPDATE orders SET validated = true");
  }
}

@Component("inventoryDelegate")
public class InventoryDelegate {
  public void reserveInventory() {
    // Reserve inventory through an external service.
  }
}`;

const state = {
  activeFilePath: '',
  analysis: null,
  bundle: null,
  bundleRefreshTimer: null,
  discovery: null,
};

const refs = {
  analysisForm: document.getElementById('analysisForm'),
  analyzeBtn: document.getElementById('analyzeBtn'),
  bpmnFile: document.getElementById('bpmnFile'),
  bpmnXml: document.getElementById('bpmnXml'),
  branchName: document.getElementById('branchName'),
  clearDiscoveryBtn: document.getElementById('clearDiscoveryBtn'),
  codeContext: document.getElementById('codeContext'),
  codeFile: document.getElementById('codeFile'),
  commitMessage: document.getElementById('commitMessage'),
  deliveryStatus: document.getElementById('deliveryStatus'),
  discoveryState: document.getElementById('discoveryState'),
  discoverySummary: document.getElementById('discoverySummary'),
  downloadBtn: document.getElementById('downloadBtn'),
  engine: document.getElementById('engine'),
  fileList: document.getElementById('fileList'),
  filePreview: document.getElementById('filePreview'),
  findingsList: document.getElementById('findingsList'),
  gitBtn: document.getElementById('gitBtn'),
  gitForm: document.getElementById('gitForm'),
  initializeRepo: document.getElementById('initializeRepo'),
  loadSampleBtn: document.getElementById('loadSampleBtn'),
  processSelect: document.getElementById('processSelect'),
  projectArchive: document.getElementById('projectArchive'),
  projectName: document.getElementById('projectName'),
  repositoryPath: document.getElementById('repositoryPath'),
  resolutionList: document.getElementById('resolutionList'),
  scanArchiveBtn: document.getElementById('scanArchiveBtn'),
  scoreGrid: document.getElementById('scoreGrid'),
  summaryNarrative: document.getElementById('summaryNarrative'),
  summaryState: document.getElementById('summaryState'),
  toast: document.getElementById('toast'),
};

function escapeHtml(value = '') {
  return value
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function showToast(message) {
  refs.toast.textContent = message;
  refs.toast.classList.add('visible');
  window.clearTimeout(showToast.timeoutId);
  showToast.timeoutId = window.setTimeout(() => {
    refs.toast.classList.remove('visible');
  }, 2600);
}

async function postJson(url, payload) {
  const response = await fetch(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(payload),
  });

  if (!response.ok) {
    const failure = await response.json().catch(() => ({ error: 'Request failed.' }));
    throw new Error(failure.error || 'Request failed.');
  }

  return response.json();
}

async function postFormData(url, payload) {
  const response = await fetch(url, {
    method: 'POST',
    body: payload,
  });

  if (!response.ok) {
    const failure = await response.json().catch(() => ({ error: 'Request failed.' }));
    throw new Error(failure.error || 'Request failed.');
  }

  return response.json();
}

function setBusy(button, busy, label) {
  button.disabled = busy;
  if (busy) {
    button.dataset.label = button.textContent;
    button.textContent = label;
    return;
  }
  button.textContent = button.dataset.label || button.textContent;
}

function slugify(value = '') {
  return (
    value
      .toLowerCase()
      .trim()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '') || 'migration'
  );
}

function loadSample() {
  state.discovery = null;
  refs.projectArchive.value = '';
  refs.bpmnXml.value = sampleBpmn;
  refs.codeContext.value = sampleCodeContext;
  refs.projectName.value = 'Order orchestration pilot';
  refs.branchName.value = 'migration/order-orchestration';
}

function resetAssessment() {
  state.analysis = null;
  state.bundle = null;
  state.activeFilePath = '';
  renderSummary();
  renderFindings();
  renderResolutionItems();
  renderFiles();
  renderDeliveryState();
}

function renderDiscovery() {
  if (!state.discovery) {
    refs.discoveryState.style.display = 'block';
    refs.discoverySummary.innerHTML = '';
    refs.processSelect.innerHTML = '<option value="">Scan a project archive first</option>';
    refs.processSelect.disabled = true;
    refs.clearDiscoveryBtn.disabled = true;
    return;
  }

  const previousSelection = refs.processSelect.value;
  refs.processSelect.innerHTML = state.discovery.processes
    .map(
      (process) => `
        <option value="${escapeHtml(process.processRef)}">
          ${escapeHtml(process.processName)} · ${escapeHtml(process.sourcePath)}
        </option>
      `,
    )
    .join('');
  refs.processSelect.value = state.discovery.processes.some((process) => process.processRef === previousSelection)
    ? previousSelection
    : state.discovery.processes[0].processRef;
  refs.processSelect.disabled = false;
  refs.clearDiscoveryBtn.disabled = false;
  refs.discoveryState.style.display = 'none';

  const selectedProcess =
    state.discovery.processes.find((process) => process.processRef === refs.processSelect.value) ||
    state.discovery.processes[0];
  const detectedLanguages = state.discovery.detectedLanguages.length
    ? state.discovery.detectedLanguages.join(', ')
    : 'not detected';
  const dependencySummary = [
    selectedProcess.delegates.length ? `Delegates: ${selectedProcess.delegates.join(', ')}` : '',
    selectedProcess.forms.length ? `Forms: ${selectedProcess.forms.join(', ')}` : '',
    selectedProcess.decisionRefs.length ? `DMN: ${selectedProcess.decisionRefs.join(', ')}` : '',
    selectedProcess.calledElements.length ? `Called elements: ${selectedProcess.calledElements.join(', ')}` : '',
  ]
    .filter(Boolean)
    .map((value) => escapeHtml(value))
    .join('<br>');

  refs.discoverySummary.innerHTML = `
    <div class="discovery-grid">
      <article class="score-card" data-tone="accent">
        <span>Archive entries</span>
        <strong>${state.discovery.archiveEntryCount}</strong>
        <span>${escapeHtml(state.discovery.archiveName)}</span>
      </article>
      <article class="score-card" data-tone="green">
        <span>Processes found</span>
        <strong>${state.discovery.processes.length}</strong>
        <span>${state.discovery.bpmnFileCount} BPMN files discovered.</span>
      </article>
      <article class="score-card" data-tone="cyan">
        <span>Code and config</span>
        <strong>${state.discovery.codeFileCount + state.discovery.configFileCount}</strong>
        <span>${state.discovery.codeFileCount} code files, ${state.discovery.configFileCount} config files.</span>
      </article>
      <article class="score-card" data-tone="accent">
        <span>Languages</span>
        <strong>${state.discovery.detectedLanguages.length || 0}</strong>
        <span>${escapeHtml(detectedLanguages)}</span>
      </article>
    </div>
    <article class="finding-card">
      <div class="finding-header">
        <strong>${escapeHtml(selectedProcess.processName)}</strong>
        <div class="finding-meta">
          <span class="pill">${escapeHtml(selectedProcess.processId)}</span>
          <span class="pill">${escapeHtml(selectedProcess.sourcePath)}</span>
        </div>
      </div>
      <p>
        ${selectedProcess.flowNodeCount} flow nodes discovered. ${selectedProcess.supportedFlowNodes}
        supported, ${selectedProcess.partialFlowNodes} partial, ${selectedProcess.unsupportedFlowNodes}
        unsupported.
      </p>
      <p>
        <strong>Dependencies:</strong><br />
        ${dependencySummary || 'No delegates, forms, DMN references, or call activities were discovered for this process.'}
      </p>
      <p>
        Selecting a process loads its BPMN XML and the aggregated project code context into the
        editors below.
      </p>
    </article>
    ${
      state.discovery.notes.length
        ? `<div class="summary-note">${state.discovery.notes.map((note) => escapeHtml(note)).join('<br />')}</div>`
        : ''
    }
  `;
}

function applyDiscoveredProcess(processRef, options = {}) {
  if (!state.discovery) {
    return;
  }

  const process = state.discovery.processes.find((item) => item.processRef === processRef);
  if (!process) {
    return;
  }

  refs.processSelect.value = process.processRef;
  refs.bpmnXml.value = process.bpmnXml;
  refs.codeContext.value = state.discovery.codeContext || '';
  if (!refs.projectName.value.trim()) {
    refs.projectName.value = state.discovery.projectName;
  }
  if (!refs.branchName.value.trim() || refs.branchName.value.startsWith('migration/')) {
    refs.branchName.value = `migration/${slugify(process.processName || process.processId)}`;
  }

  renderDiscovery();
  resetAssessment();

  if (options.announce) {
    showToast(`Loaded ${process.processName} from the scanned archive into the editors.`);
  }
}

async function handleProjectScan() {
  const archive = refs.projectArchive.files?.[0];
  if (!archive) {
    showToast('Select a project ZIP archive before scanning.');
    return;
  }

  const payload = new FormData();
  payload.append('projectName', refs.projectName.value);
  payload.append('engine', refs.engine.value);
  payload.append('archive', archive);

  setBusy(refs.scanArchiveBtn, true, 'Scanning archive...');
  try {
    const response = await postFormData('/api/discover-project', payload);
    state.discovery = response.discovery;
    refs.projectName.value = response.discovery.projectName || refs.projectName.value;
    renderDiscovery();
    applyDiscoveredProcess(state.discovery.processes[0].processRef);
    showToast(
      `Discovered ${state.discovery.processes.length} process${state.discovery.processes.length === 1 ? '' : 'es'} in ${state.discovery.archiveName}.`,
    );
  } catch (error) {
    showToast(error.message);
  } finally {
    setBusy(refs.scanArchiveBtn, false, 'Scanning archive...');
  }
}

function clearDiscovery(options = {}) {
  state.discovery = null;
  refs.projectArchive.value = '';
  renderDiscovery();
  resetAssessment();

  if (!options.silent) {
    showToast('Project scan cleared. You can continue with manual BPMN and code input.');
  }
}

function renderSummary() {
  if (!state.analysis) {
    refs.summaryState.style.display = 'block';
    refs.scoreGrid.innerHTML = '';
    refs.summaryNarrative.innerHTML = '';
    return;
  }

  refs.summaryState.style.display = 'none';
  const { score, codeAnalysis, processModel, recommendations } = state.analysis;
  const openItems = state.analysis.resolutionItems.filter((item) => item.status !== 'resolved').length;

  refs.scoreGrid.innerHTML = `
    <article class="score-card" data-tone="accent">
      <span>Automation score</span>
      <strong>${score.automationScore}</strong>
      <span>${escapeHtml(score.summary)}</span>
    </article>
    <article class="score-card" data-tone="green">
      <span>Confidence</span>
      <strong>${score.confidenceScore}%</strong>
      <span>Code-aware estimate with linkage coverage of ${codeAnalysis.linkCoverage}%.</span>
    </article>
    <article class="score-card" data-tone="cyan">
      <span>Coverage</span>
      <strong>${score.coveragePercent}%</strong>
      <span>${processModel.rawStats.supportedFlowNodes} supported, ${processModel.rawStats.partialFlowNodes} partial, ${processModel.rawStats.unsupportedFlowNodes} unsupported.</span>
    </article>
    <article class="score-card" data-tone="accent">
      <span>Human queue</span>
      <strong>${openItems}</strong>
      <span>${score.manualEffort} manual effort expected after conversion.</span>
    </article>
  `;

  refs.summaryNarrative.innerHTML = `
    <div class="summary-note">${escapeHtml(score.summary)}</div>
    <div class="summary-note">${escapeHtml(codeAnalysis.hotspots.join(' ') || 'No major code hotspots detected in the supplied context.')}</div>
    <div class="summary-note">${recommendations.map((item) => `• ${escapeHtml(item)}`).join('<br>')}</div>
  `;
}

function badgeClass(value) {
  return escapeHtml((value || 'open').toLowerCase());
}

function renderFindings() {
  if (!state.analysis) {
    refs.findingsList.textContent = 'Findings appear here after the first assessment.';
    return;
  }

  refs.findingsList.innerHTML = state.analysis.findings
    .map(
      (finding) => `
        <article class="finding-card">
          <div class="finding-header">
            <strong>${escapeHtml(finding.elementName)}</strong>
            <div class="finding-meta">
              <span class="badge ${badgeClass(finding.severity)}">${escapeHtml(finding.severity)}</span>
              <span class="pill">${escapeHtml(finding.type)}</span>
            </div>
          </div>
          <p>${escapeHtml(finding.message)}</p>
          <p><strong>Suggested Temporal pattern:</strong> ${escapeHtml(finding.suggestedPattern)}</p>
        </article>
      `,
    )
    .join('');
}

function renderFiles() {
  if (!state.bundle) {
    refs.fileList.textContent = 'Generated files will appear here.';
    refs.filePreview.textContent = 'Run an assessment to preview generated workflow, activity, and migration files.';
    return;
  }

  if (!state.activeFilePath || !state.bundle.files.find((file) => file.path === state.activeFilePath)) {
    const preferredFile =
      state.bundle.files.find((file) => file.path.includes('/workflow/') && file.path.endsWith('WorkflowImpl.java'))?.path ||
      state.bundle.files.find((file) => file.path.includes('/workflow/'))?.path ||
      state.bundle.files[0]?.path ||
      '';
    state.activeFilePath = preferredFile;
  }

  refs.fileList.innerHTML = state.bundle.files
    .map(
      (file) => `
        <button class="file-button ${file.path === state.activeFilePath ? 'active' : ''}" type="button" data-path="${escapeHtml(file.path)}">
          ${escapeHtml(file.path)}
        </button>
      `,
    )
    .join('');

  const activeFile = state.bundle.files.find((file) => file.path === state.activeFilePath);
  refs.filePreview.textContent = activeFile?.content ?? 'Select a generated file to preview its contents.';

  refs.fileList.querySelectorAll('[data-path]').forEach((button) => {
    button.addEventListener('click', () => {
      state.activeFilePath = button.dataset.path;
      renderFiles();
    });
  });
}

function scheduleBundleRefresh() {
  window.clearTimeout(state.bundleRefreshTimer);
  state.bundleRefreshTimer = window.setTimeout(async () => {
    if (!state.analysis) {
      return;
    }

    try {
      const response = await postJson('/api/bundle', { analysis: state.analysis });
      state.bundle = response.bundle;
      renderFiles();
    } catch (error) {
      showToast(error.message);
    }
  }, 220);
}

function updateResolutionItem(id, patch) {
  state.analysis.resolutionItems = state.analysis.resolutionItems.map((item) =>
    item.id === id ? { ...item, ...patch } : item,
  );
  renderSummary();
  renderResolutionItems();
  scheduleBundleRefresh();
}

function renderResolutionItems() {
  if (!state.analysis) {
    refs.resolutionList.textContent = 'Review items will appear here after assessment.';
    return;
  }

  refs.resolutionList.innerHTML = state.analysis.resolutionItems
    .map(
      (item) => `
        <article class="resolution-item">
          <div class="resolution-header">
            <div>
              <strong>${escapeHtml(item.id)} · ${escapeHtml(item.sourceElementName)}</strong>
              <p>${escapeHtml(item.summary)}</p>
            </div>
            <div class="resolution-meta">
              <span class="badge ${badgeClass(item.severity)}">${escapeHtml(item.severity)}</span>
              <span class="pill">${escapeHtml(item.owner)}</span>
            </div>
          </div>
          <p><strong>Suggested pattern:</strong> ${escapeHtml(item.suggestedPattern)}</p>
          <div class="resolution-controls">
            <label>
              <span>Status</span>
              <select data-resolution-status="${escapeHtml(item.id)}">
                ${['open', 'in-progress', 'resolved', 'deferred']
                  .map(
                    (status) =>
                      `<option value="${status}" ${status === item.status ? 'selected' : ''}>${status}</option>`,
                  )
                  .join('')}
              </select>
            </label>
            <label>
              <span>Reviewer note</span>
              <textarea data-resolution-note="${escapeHtml(item.id)}" rows="3">${escapeHtml(item.note)}</textarea>
            </label>
          </div>
        </article>
      `,
    )
    .join('');

  refs.resolutionList.querySelectorAll('[data-resolution-status]').forEach((select) => {
    select.addEventListener('change', () => {
      updateResolutionItem(select.dataset.resolutionStatus, { status: select.value });
    });
  });

  refs.resolutionList.querySelectorAll('[data-resolution-note]').forEach((textarea) => {
    textarea.addEventListener('input', () => {
      updateResolutionItem(textarea.dataset.resolutionNote, { note: textarea.value });
    });
  });
}

function renderDeliveryState() {
  const ready = Boolean(state.analysis);
  refs.downloadBtn.disabled = !ready;
  refs.gitBtn.disabled = !ready;
  refs.deliveryStatus.textContent = ready
    ? 'Bundle is ready. You can download the archive or commit it into a local Git repository path.'
    : 'Delivery actions unlock after a successful assessment.';
}

async function handleAnalyze(event) {
  event.preventDefault();

  if (!refs.bpmnXml.value.trim()) {
    showToast('Add BPMN XML or scan a project archive before running the assessment.');
    return;
  }

  setBusy(refs.analyzeBtn, true, 'Scoring migration...');
  try {
    const response = await postJson('/api/analyze', {
      bpmnXml: refs.bpmnXml.value,
      codeContext: refs.codeContext.value,
      engine: refs.engine.value,
      projectName: refs.projectName.value,
    });
    state.analysis = response.analysis;
    state.bundle = response.bundle;
    state.activeFilePath = '';
    renderSummary();
    renderFindings();
    renderResolutionItems();
    renderFiles();
    renderDeliveryState();
    showToast('Assessment complete. Review the score, findings, and generated scaffold.');
  } catch (error) {
    showToast(error.message);
  } finally {
    setBusy(refs.analyzeBtn, false, 'Scoring migration...');
  }
}

async function handleDownload() {
  if (!state.analysis) {
    return;
  }

  setBusy(refs.downloadBtn, true, 'Preparing archive...');
  try {
    const response = await fetch('/api/download', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ analysis: state.analysis }),
    });

    if (!response.ok) {
      const failure = await response.json().catch(() => ({ error: 'Download failed.' }));
      throw new Error(failure.error || 'Download failed.');
    }

    const blob = await response.blob();
    const downloadUrl = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = downloadUrl;
    const header = response.headers.get('content-disposition') || '';
    const match = header.match(/filename="([^"]+)"/i);
    anchor.download = match?.[1] || 'migration-bundle.zip';
    anchor.click();
    URL.revokeObjectURL(downloadUrl);
    showToast('Bundle download started.');
  } catch (error) {
    showToast(error.message);
  } finally {
    setBusy(refs.downloadBtn, false, 'Preparing archive...');
  }
}

async function handleGitCommit(event) {
  event.preventDefault();
  if (!state.analysis) {
    return;
  }

  setBusy(refs.gitBtn, true, 'Committing bundle...');
  try {
    const response = await postJson('/api/git-export', {
      analysis: state.analysis,
      branchName: refs.branchName.value,
      commitMessage: refs.commitMessage.value,
      initializeRepo: refs.initializeRepo.checked,
      repositoryPath: refs.repositoryPath.value,
    });

    const result = response.result;
    refs.deliveryStatus.textContent = result.committed
      ? `Committed ${result.exportRoot} to ${result.repoRoot} on branch ${result.branch} (${result.commitSha.slice(0, 7)}).`
      : `Bundle was written to ${result.exportRoot}, but no new Git changes were detected on ${result.branch}.`;
    showToast('Git delivery completed.');
  } catch (error) {
    showToast(error.message);
  } finally {
    setBusy(refs.gitBtn, false, 'Committing bundle...');
  }
}

async function handleFileInput(fileInput, targetArea) {
  const file = fileInput.files?.[0];
  if (!file) {
    return;
  }

  targetArea.value = await file.text();
  resetAssessment();
  showToast(`${file.name} loaded.`);
}

function init() {
  loadSample();
  renderDiscovery();
  renderSummary();
  renderFindings();
  renderResolutionItems();
  renderFiles();
  renderDeliveryState();

  refs.loadSampleBtn.addEventListener('click', () => {
    loadSample();
    renderDiscovery();
    resetAssessment();
    showToast('Sample BPMN and code context loaded.');
  });
  refs.analysisForm.addEventListener('submit', handleAnalyze);
  refs.scanArchiveBtn.addEventListener('click', handleProjectScan);
  refs.clearDiscoveryBtn.addEventListener('click', () => clearDiscovery());
  refs.downloadBtn.addEventListener('click', handleDownload);
  refs.gitForm.addEventListener('submit', handleGitCommit);
  refs.processSelect.addEventListener('change', () => {
    applyDiscoveredProcess(refs.processSelect.value, { announce: true });
  });
  refs.bpmnFile.addEventListener('change', () => handleFileInput(refs.bpmnFile, refs.bpmnXml));
  refs.codeFile.addEventListener('change', () => handleFileInput(refs.codeFile, refs.codeContext));
}

init();
