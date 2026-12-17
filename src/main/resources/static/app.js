// Demo page. Server values are inserted with textContent only.

const DASH = "\u2014";
const OUTCOMES = ["APPROVED", "DECLINED", "FAILED", "REVERSED", "INCONSISTENT", "UNKNOWN"];

const form = document.getElementById("demo-form");
const seedInput = document.getElementById("seed");
const noiseInput = document.getElementById("noise");
const runButton = document.getElementById("run");
const errorBox = document.getElementById("error");
const summary = document.getElementById("summary");
const filters = document.getElementById("filters");
const tableWrap = document.getElementById("table-wrap");
const rows = document.getElementById("rows");
const empty = document.getElementById("empty");
const detailPanel = document.getElementById("detail");

const state = {
  run: null,
  filter: "ALL",
  selectedKey: null
};

let busy = false;
let detailSeq = 0;

form.addEventListener("submit", (event) => {
  event.preventDefault();
  runDemo();
});

async function runDemo() {
  if (busy) {
    return;
  }
  busy = true;
  runButton.disabled = true;
  clearNode(errorBox);
  errorBox.hidden = true;
  detailSeq += 1;
  try {
    const response = await fetch(demoUrl(), {
      method: "POST",
      headers: { Accept: "application/json, application/problem+json" }
    });
    const body = await readJson(response);
    if (!response.ok) {
      clearResults();
      showProblem(errorBox, body, response.status);
      return;
    }
    state.run = body;
    state.filter = "ALL";
    state.selectedKey = null;
    clearNode(detailPanel);
    detailPanel.hidden = true;
    renderSummary();
    renderFilters();
    renderRows();
    tableWrap.hidden = false;
  } catch (ignore) {
    clearResults();
    showProblem(errorBox, {
      title: "Request failed",
      detail: "The demo service did not respond."
    }, 0);
  } finally {
    busy = false;
    runButton.disabled = false;
  }
}

function demoUrl() {
  const params = new URLSearchParams();
  const seed = seedInput.value.trim();
  if (seed !== "") {
    params.set("seed", seed);
  }
  params.set("noise", noiseInput.checked ? "true" : "false");
  return "/api/demo?" + params.toString();
}

function renderSummary() {
  const run = state.run;
  summary.hidden = false;
  summary.textContent = num(run.linesParsed) + " lines parsed, "
    + num(run.linesRejected) + " lines rejected, "
    + num(run.totalTransactions) + " transactions, "
    + num(run.failedTransactions) + " failed";
}

function renderFilters() {
  clearNode(filters);
  filters.hidden = false;
  addFilter("ALL", "All");
  const present = new Set((state.run.transactions || []).map((tx) => tx && tx.outcome));
  for (const outcome of OUTCOMES) {
    if (present.has(outcome)) {
      addFilter(outcome, outcome);
    }
  }
  markActiveFilter();
}

function addFilter(id, label) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = "filter";
  button.dataset.filter = id;
  button.append(
    el("span", "filter-name", label),
    el("span", "filter-count", String(countFor(id)))
  );
  button.addEventListener("click", () => {
    state.filter = id;
    markActiveFilter();
    renderRows();
  });
  filters.append(button);
}

function markActiveFilter() {
  for (const button of filters.querySelectorAll("button")) {
    const active = button.dataset.filter === state.filter;
    button.classList.toggle("is-active", active);
    button.setAttribute("aria-pressed", active ? "true" : "false");
  }
}

function countFor(filter) {
  const all = (state.run && state.run.transactions) || [];
  if (filter === "ALL") {
    return all.length;
  }
  return all.filter((tx) => tx && tx.outcome === filter).length;
}

function renderRows() {
  clearNode(rows);
  const list = visibleTransactions();
  empty.hidden = list.length !== 0;
  for (const tx of list) {
    rows.append(renderRow(tx));
  }
}

function visibleTransactions() {
  const all = (state.run && state.run.transactions) || [];
  if (state.filter === "ALL") {
    return all;
  }
  return all.filter((tx) => tx && tx.outcome === state.filter);
}

function renderRow(tx) {
  const row = document.createElement("tr");
  row.className = outcomeClass(tx && tx.outcome);
  const selected = tx && tx.key === state.selectedKey;
  if (selected) {
    row.classList.add("is-selected");
  }
  row.tabIndex = 0;
  row.setAttribute("aria-selected", selected ? "true" : "false");
  row.append(
    cell(tx && tx.key, "key"),
    cell(tx && tx.outcome),
    cell(tx && tx.rootCause),
    cell(tx && tx.severity),
    cell(tx && tx.diagnosis, "diagnosis")
  );
  const open = () => {
    if (tx && tx.key) {
      openTransaction(tx.key);
    }
  };
  row.addEventListener("click", open);
  row.addEventListener("keydown", (event) => {
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      open();
    }
  });
  return row;
}

async function openTransaction(key) {
  if (!state.run || !state.run.runId) {
    return;
  }
  const seq = ++detailSeq;
  const runId = state.run.runId;
  state.selectedKey = key;
  renderRows();
  clearNode(detailPanel);
  detailPanel.hidden = false;
  detailPanel.append(el("p", "loading", "Loading transaction..."));
  try {
    const response = await fetch(transactionUrl(runId, key), {
      headers: { Accept: "application/json, application/problem+json" }
    });
    const body = await readJson(response);
    if (seq !== detailSeq) {
      return;
    }
    if (!response.ok) {
      showProblem(detailPanel, body, response.status);
      return;
    }
    renderDetail(body);
    detailPanel.scrollIntoView({ behavior: "smooth", block: "nearest" });
  } catch (ignore) {
    if (seq !== detailSeq) {
      return;
    }
    showProblem(detailPanel, {
      title: "Request failed",
      detail: "The demo service did not respond."
    }, 0);
  }
}

function transactionUrl(runId, key) {
  return "/api/analyses/" + encodeURIComponent(runId) + "/transactions/" + encodeURIComponent(key);
}

function renderDetail(detail) {
  clearNode(detailPanel);
  detailPanel.hidden = false;
  const evidence = evidenceSet(detail);

  detailPanel.append(el("h2", "detail-key", text(detail.key)));
  detailPanel.append(el("p", "diagnosis", text(detail.diagnosis)));
  detailPanel.append(facts(detail));

  detailPanel.append(el("h3", null, "Timeline"));
  detailPanel.append(legend());
  const highlighted = appendTimeline(detail.timeline, evidence);
  if (highlighted > 0) {
    detailPanel.append(el("p", "caption", "Highlighted rows are the root cause evidence."));
  }

  detailPanel.append(el("h3", null, "Hop latencies"));
  appendHops(detail.hopLatencies);

  detailPanel.append(el("h3", null, "Findings"));
  appendFindings(detail.findings, detail.rootCause);
}

function facts(detail) {
  const line = el("p", "facts");
  line.append(
    labeled("Outcome", detail.outcome),
    el("span", "sep", " \u00b7 "),
    labeled("Root cause", detail.rootCause),
    el("span", "sep", " \u00b7 "),
    labeled("Severity", detail.severity),
    el("span", "sep", " \u00b7 "),
    labeled("Total", formatMs(detail.totalLatencyMs))
  );
  return line;
}

function labeled(name, value) {
  const span = document.createElement("span");
  span.append(el("span", "fact-name", name + " "), el("span", "fact-value", text(value)));
  return span;
}

function legend() {
  const row = el("div", "legend");
  for (const name of ["ATM_GATEWAY", "SWITCH", "PAYMENT_HOST", "ISSUER_BANK"]) {
    row.append(el("span", componentClass(name), name));
  }
  return row;
}

function appendTimeline(events, evidence) {
  const items = Array.isArray(events) ? events : [];
  if (items.length === 0) {
    detailPanel.append(el("p", "caption", "No timeline events."));
    return 0;
  }
  const scroll = el("div", "timeline-scroll");
  const head = el("div", "event event-head");
  head.append(
    el("span", null, "Time"),
    el("span", null, "Component"),
    el("span", null, "Direction"),
    el("span", null, "MTI"),
    el("span", null, "rc")
  );
  const list = document.createElement("ol");
  list.className = "timeline";
  let highlighted = 0;
  for (const event of items) {
    const file = event && event.file ? String(event.file) : "";
    const lineNo = event && typeof event.lineNumber === "number" ? event.lineNumber : null;
    const isEvidence = lineNo !== null && evidence.has(file + ":" + lineNo);
    const item = document.createElement("li");
    item.className = "event";
    if (isEvidence) {
      item.classList.add("is-evidence");
      highlighted += 1;
    }
    item.append(
      el("span", "time", formatTime(event && event.timestamp)),
      el("span", componentClass(event && event.component), text(event && event.component)),
      el("span", "dir", text(event && event.direction)),
      el("span", "mti", text(event && event.mti)),
      el("span", "rc", responseCode(event))
    );
    if (isEvidence) {
      item.append(el("span", "evidence-tag", "evidence"));
    }
    list.append(item);
  }
  scroll.append(head, list);
  detailPanel.append(scroll);
  return highlighted;
}

function appendHops(hops) {
  const items = Array.isArray(hops) ? hops : [];
  if (items.length === 0) {
    detailPanel.append(el("p", "caption", "No hop latencies."));
    return;
  }
  const table = document.createElement("table");
  table.className = "hops";
  const headRow = document.createElement("tr");
  headRow.append(th("Component"), th("MTI"), th("Latency"));
  const thead = document.createElement("thead");
  thead.append(headRow);
  const tbody = document.createElement("tbody");
  for (const hop of items) {
    const row = document.createElement("tr");
    const component = document.createElement("td");
    component.append(el("span", componentClass(hop && hop.component), text(hop && hop.component)));
    const mti = document.createElement("td");
    mti.className = "mti";
    mti.textContent = text(hop && hop.requestMti);
    const latency = document.createElement("td");
    latency.textContent = formatMs(hop && hop.latencyMs);
    row.append(component, mti, latency);
    tbody.append(row);
  }
  table.append(thead, tbody);
  detailPanel.append(table);
}

function appendFindings(findings, rootCause) {
  const items = Array.isArray(findings) ? findings : [];
  if (items.length === 0) {
    detailPanel.append(el("p", "caption", "No findings."));
    return;
  }
  const list = document.createElement("ul");
  list.className = "findings";
  for (const finding of items) {
    const item = document.createElement("li");
    item.className = "finding";
    const isRoot = !!(finding && finding.code === rootCause);
    if (isRoot) {
      item.classList.add("is-root");
    }
    const head = el("div", "finding-head");
    if (isRoot) {
      head.append(el("span", "root-tag", "Root"));
    }
    head.append(
      el("span", severityClass(finding && finding.severity), text(finding && finding.severity)),
      el("span", "code", text(finding && finding.code))
    );
    item.append(head);
    if (finding && finding.message) {
      item.append(el("p", "finding-message", String(finding.message)));
    }
    const evidence = finding && Array.isArray(finding.evidence) ? finding.evidence : [];
    if (evidence.length > 0) {
      const evidenceList = document.createElement("ul");
      evidenceList.className = "evidence-list";
      for (const entry of evidence) {
        evidenceList.append(el("li", null, fileLine(entry)));
      }
      item.append(evidenceList);
    }
    list.append(item);
  }
  detailPanel.append(list);
}

function evidenceSet(detail) {
  const keys = new Set();
  const findings = detail && Array.isArray(detail.findings) ? detail.findings : [];
  for (const finding of findings) {
    if (!finding || finding.code !== detail.rootCause) {
      continue;
    }
    const evidence = Array.isArray(finding.evidence) ? finding.evidence : [];
    for (const entry of evidence) {
      if (entry && entry.file && typeof entry.lineNumber === "number") {
        keys.add(String(entry.file) + ":" + entry.lineNumber);
      }
    }
  }
  return keys;
}

function fileLine(entry) {
  const file = entry && entry.file ? String(entry.file) : "unknown";
  const line = entry && typeof entry.lineNumber === "number" ? String(entry.lineNumber) : "?";
  return file + ":" + line;
}

function showProblem(container, body, status) {
  clearNode(container);
  container.hidden = false;
  const box = container.classList.contains("error") ? container : el("div", "error");
  box.append(
    el("p", "error-title", problemTitle(body)),
    el("p", "error-detail", problemDetail(body, status))
  );
  if (box !== container) {
    container.append(box);
  }
}

function problemTitle(body) {
  if (body && typeof body.title === "string" && body.title.trim() !== "") {
    return body.title;
  }
  return "Request failed";
}

function problemDetail(body, status) {
  if (body && typeof body.detail === "string" && body.detail.trim() !== "") {
    return body.detail;
  }
  if (status) {
    return "HTTP " + status;
  }
  return "The request failed.";
}

function clearResults() {
  state.run = null;
  state.filter = "ALL";
  state.selectedKey = null;
  summary.hidden = true;
  summary.textContent = "";
  filters.hidden = true;
  clearNode(filters);
  tableWrap.hidden = true;
  clearNode(rows);
  empty.hidden = true;
  detailPanel.hidden = true;
  clearNode(detailPanel);
}

async function readJson(response) {
  const raw = await response.text();
  if (raw === "") {
    return null;
  }
  try {
    return JSON.parse(raw);
  } catch (ignore) {
    return { title: "Request failed", detail: raw };
  }
}

function formatTime(iso) {
  if (typeof iso !== "string" || iso === "") {
    return DASH;
  }
  const match = /T(\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?/.exec(iso);
  if (!match) {
    return iso;
  }
  const fraction = (match[4] || "0").padEnd(3, "0").slice(0, 3);
  return match[1] + ":" + match[2] + ":" + match[3] + "." + fraction;
}

function formatMs(value) {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    return DASH;
  }
  return value.toLocaleString("en-US") + " ms";
}

function responseCode(event) {
  const fields = event && event.fields;
  if (!fields || fields.rc === undefined || fields.rc === null || fields.rc === "") {
    return DASH;
  }
  return String(fields.rc);
}

function outcomeClass(outcome) {
  switch (outcome) {
    case "APPROVED":
      return "outcome-approved";
    case "DECLINED":
      return "outcome-declined";
    case "FAILED":
      return "outcome-failed";
    case "INCONSISTENT":
      return "outcome-inconsistent";
    case "UNKNOWN":
      return "outcome-unknown";
    case "REVERSED":
      return "outcome-reversed";
    default:
      return "outcome-other";
  }
}

function componentClass(name) {
  switch (name) {
    case "ATM_GATEWAY":
      return "comp comp-atm";
    case "SWITCH":
      return "comp comp-switch";
    case "PAYMENT_HOST":
      return "comp comp-host";
    case "ISSUER_BANK":
      return "comp comp-issuer";
    default:
      return "comp comp-other";
  }
}

function severityClass(severity) {
  switch (severity) {
    case "INFO":
      return "sev sev-info";
    case "WARNING":
      return "sev sev-warning";
    case "ERROR":
      return "sev sev-error";
    case "CRITICAL":
      return "sev sev-critical";
    default:
      return "sev sev-other";
  }
}

function cell(value, className) {
  const td = document.createElement("td");
  if (className) {
    td.className = className;
  }
  td.textContent = text(value);
  return td;
}

function th(label) {
  const node = document.createElement("th");
  node.scope = "col";
  node.textContent = label;
  return node;
}

function el(tag, className, textValue) {
  const node = document.createElement(tag);
  if (className) {
    node.className = className;
  }
  if (textValue !== undefined && textValue !== null) {
    node.textContent = textValue;
  }
  return node;
}

function text(value) {
  if (value === null || value === undefined || value === "") {
    return DASH;
  }
  return String(value);
}

function num(value) {
  return typeof value === "number" && Number.isFinite(value) ? String(value) : DASH;
}

function clearNode(node) {
  while (node.firstChild) {
    node.removeChild(node.firstChild);
  }
}
