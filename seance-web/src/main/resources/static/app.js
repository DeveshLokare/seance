// Séance UI. One ES module, no dependencies, no build step.
// Every server value is inserted as text (textContent or text nodes), never as HTML.

const $ = (id) => document.getElementById(id);

const state = {
  samples: [],
  java: '',
  names: {},
  links: null,        // { cobolOf: number[], javaOf: Map<number, number[]> } or null when stale
  stale: false,
  errorMark: null,    // { line, column } of the last 422, or null
  translateSeq: 0,
  explainSeq: 0,
  verifySeq: 0,
  currentJavaLine: -1,
  explanation: null,  // the last /api/explain body for the current Summon
};

const el = {
  select: $('sample-select'),
  description: $('sample-description'),
  editor: $('cobol'),
  gutter: $('cobol-gutter'),
  highlight: $('cobol-highlight'),
  errorBar: $('cobol-error-bar'),
  summon: $('summon'),
  summonLoading: $('summon-loading'),
  translateError: $('translate-error'),
  javaView: $('java-view'),
  javaStale: $('java-stale'),
  warnings: $('warnings'),
  explainBody: $('explain-body'),
  explainLoading: $('explain-loading'),
  runCount: $('run-count'),
  verify: $('verify'),
  haunt: $('haunt'),
  verifyLoading: $('verify-loading'),
  verifyResult: $('verify-result'),
  announcer: $('announcer'),
  candle: $('candle'),
};

// ------------------------------------------------------------------ helpers

function node(tag, className, text) {
  const e = document.createElement(tag);
  if (className) e.className = className;
  if (text !== undefined && text !== null) e.textContent = String(text);
  return e;
}

function clear(e) {
  while (e.firstChild) e.removeChild(e.firstChild);
}

function announce(text) {
  el.announcer.textContent = '';
  // A separate task, so screen readers notice the change even for the same text.
  setTimeout(() => { el.announcer.textContent = text; }, 50);
}

function fixedText(status) {
  if (status === 413) return 'The program is too large (limit 50 KB)';
  if (status === 429) return 'Too many requests. Please wait a few seconds.';
  if (status === 502 || status === 503 || status === 504) return 'The Séance server is not responding. Please try again.';
  return `Request failed (HTTP ${status})`;
}

/** Returns { ok, status, data, retryAfter }. A non-JSON response or a network failure still yields an Error_Body. */
async function fetchJson(url, body) {
  let response;
  try {
    const init = body === undefined ? {} : {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    };
    response = await fetch(url, init);
  } catch (e) {
    return { ok: false, status: 0, data: { error: 'Could not reach the Séance server', line: 0, column: 0 }, retryAfter: null };
  }
  const retryAfter = response.headers.get('Retry-After');
  let data = null;
  const type = response.headers.get('Content-Type') || '';
  if (type.includes('application/json')) {
    try { data = await response.json(); } catch (e) { data = null; }
  }
  if (data === null || (!response.ok && typeof data.error !== 'string')) {
    data = { error: fixedText(response.status), line: 0, column: 0 };
  }
  return { ok: response.ok, status: response.status, data, retryAfter };
}

// ------------------------------------------------------------------ COBOL editor

let lineHeight = 20;
let paddingTop = 8;

function measureEditor() {
  const style = getComputedStyle(el.editor);
  const lh = parseFloat(style.lineHeight);
  if (!Number.isNaN(lh) && lh > 0) lineHeight = lh;
  const pt = parseFloat(style.paddingTop);
  if (!Number.isNaN(pt)) paddingTop = pt;
}

function editorLines() {
  return el.editor.value.split('\n');
}

function renderGutter() {
  const count = editorLines().length;
  const existing = el.gutter.childElementCount;
  for (let i = existing; i < count; i++) el.gutter.appendChild(node('div', 'gn', i + 1));
  while (el.gutter.childElementCount > count) el.gutter.removeChild(el.gutter.lastChild);
  syncScroll();
  markGutter();
}

function syncScroll() {
  el.gutter.scrollTop = el.editor.scrollTop;
  positionBar(el.highlight, el.highlight.dataset.line);
  positionBar(el.errorBar, el.errorBar.dataset.line);
}

function positionBar(bar, line) {
  const n = Number(line);
  if (!n) { bar.hidden = true; return; }
  bar.hidden = false;
  bar.style.transform = `translateY(${paddingTop + (n - 1) * lineHeight - el.editor.scrollTop}px)`;
}

let highlightedCobol = new Set();

function markGutter() {
  const rows = el.gutter.children;
  for (let i = 0; i < rows.length; i++) {
    rows[i].classList.toggle('error', state.errorMark !== null && state.errorMark.line === i + 1);
    rows[i].classList.toggle('linked', highlightedCobol.has(i + 1));
  }
}

function lineStartOffset(line) {
  const lines = editorLines();
  let offset = 0;
  for (let i = 0; i < line - 1 && i < lines.length; i++) offset += lines[i].length + 1;
  return offset;
}

function caretLine() {
  const before = el.editor.value.slice(0, el.editor.selectionStart);
  return before.split('\n').length;
}

function scrollEditorTo(line) {
  const top = (line - 1) * lineHeight;
  const view = el.editor.clientHeight - 2 * paddingTop;
  if (top < el.editor.scrollTop || top + lineHeight > el.editor.scrollTop + view) {
    el.editor.scrollTop = Math.max(0, top - view / 3);
  }
  syncScroll();
}

function setError(message, line, column) {
  el.translateError.hidden = false;
  el.translateError.textContent = line > 0 ? `${message} (line ${line}, column ${column})` : message;
  if (line > 0) {
    state.errorMark = { line, column };
    el.errorBar.dataset.line = String(line);
    markGutter();
    scrollEditorTo(line);
    const lines = editorLines();
    const text = lines[line - 1] || '';
    const offset = lineStartOffset(line) + Math.min(Math.max(column - 1, 0), text.length);
    el.editor.focus();
    el.editor.setSelectionRange(offset, offset);
  }
  announce(line > 0 ? `Error at line ${line}: ${message}` : `Error: ${message}`);
}

function clearError() {
  el.translateError.hidden = true;
  el.translateError.textContent = '';
  state.errorMark = null;
  delete el.errorBar.dataset.line;
  el.errorBar.hidden = true;
  markGutter();
}

// ------------------------------------------------------------------ Java view

const JAVA_KEYWORDS = new Set(('abstract assert boolean break byte case catch char class const continue default do double else '
  + 'enum extends final finally float for goto if implements import instanceof int interface long native new package '
  + 'private protected public return short static strictfp super switch synchronized this throw throws transient try '
  + 'void volatile while var record sealed permits yield true false null').split(' '));

/** Splits one line into [kind, text] tokens; `inComment` carries an open block comment between lines. */
function tokenizeJavaLine(line, inComment) {
  const tokens = [];
  let i = 0;
  let open = inComment;
  const push = (kind, text) => { if (text) tokens.push([kind, text]); };
  while (i < line.length) {
    if (open) {
      const end = line.indexOf('*/', i);
      if (end < 0) { push('com', line.slice(i)); i = line.length; break; }
      push('com', line.slice(i, end + 2)); i = end + 2; open = false; continue;
    }
    const c = line[i];
    if (c === '/' && line[i + 1] === '/') { push('com', line.slice(i)); break; }
    if (c === '/' && line[i + 1] === '*') { push('com', '/*'); i += 2; open = true; continue; }
    if (c === '"' || c === '\'') {
      let j = i + 1;
      while (j < line.length && line[j] !== c) j += line[j] === '\\' ? 2 : 1;
      push('str', line.slice(i, Math.min(j + 1, line.length))); i = j + 1; continue;
    }
    if (/[A-Za-z_$]/.test(c)) {
      let j = i + 1;
      while (j < line.length && /[A-Za-z0-9_$]/.test(line[j])) j++;
      const word = line.slice(i, j);
      push(JAVA_KEYWORDS.has(word) ? 'kw' : 'id', word); i = j; continue;
    }
    if (/[0-9]/.test(c)) {
      let j = i + 1;
      while (j < line.length && /[0-9_.xXa-fA-FlL]/.test(line[j])) j++;
      push('num', line.slice(i, j)); i = j; continue;
    }
    let j = i + 1;
    while (j < line.length && !/[A-Za-z0-9_$"'/]/.test(line[j])) j++;
    push('op', line.slice(i, j)); i = j;
  }
  return { tokens, open };
}

/**
 * Linked_Lines: a `// L<n>:` marker starts a link to COBOL line n; a blank line or a method's closing `    }`
 * ends it (the closing line itself is not linked).
 */
function linkJava(javaText) {
  const lines = javaText.split('\n');
  const cobolOf = new Array(lines.length).fill(0);
  const javaOf = new Map();
  let current = 0;
  for (let i = 0; i < lines.length; i++) {
    const marker = /^\s*\/\/ L(\d+): /.exec(lines[i]);
    if (marker) {
      current = Number(marker[1]);
    } else if (lines[i].trim() === '' || lines[i] === '    }') {
      current = 0;
    }
    cobolOf[i] = current;
    if (current) {
      if (!javaOf.has(current)) javaOf.set(current, []);
      javaOf.get(current).push(i);
    }
  }
  return { cobolOf, javaOf };
}

function renderJava(java) {
  clear(el.javaView);
  const lines = java.split('\n');
  if (lines.length > 1 && lines[lines.length - 1] === '') lines.pop();
  let open = false;
  lines.forEach((line, i) => {
    const row = node('div', 'jl');
    row.dataset.line = String(i);
    row.appendChild(node('span', 'ln', i + 1));
    const code = node('span', 'jc');
    const result = tokenizeJavaLine(line, open);
    open = result.open;
    for (const [kind, text] of result.tokens) {
      if (kind === 'id' || kind === 'op') {
        code.appendChild(document.createTextNode(text));
      } else {
        code.appendChild(node('span', `tok-${kind}`, text));
      }
    }
    row.appendChild(code);
    el.javaView.appendChild(row);
  });
  state.currentJavaLine = -1;
}

function javaRows() {
  return el.javaView.querySelectorAll('.jl');
}

function clearLinkHighlight() {
  javaRows().forEach((r) => r.classList.remove('linked'));
  highlightedCobol = new Set();
  delete el.highlight.dataset.line;
  el.highlight.hidden = true;
  markGutter();
}

/** Highlights COBOL line `cobolLine` and its Linked_Lines; optionally scrolls the first Java line into view. */
function highlightCobolLine(cobolLine, scrollJava) {
  clearLinkHighlight();
  if (!cobolLine) return;
  highlightedCobol = new Set([cobolLine]);
  el.highlight.dataset.line = String(cobolLine);
  positionBar(el.highlight, cobolLine);
  markGutter();
  if (!state.links) return;
  const javaLines = state.links.javaOf.get(cobolLine) || [];
  const rows = javaRows();
  javaLines.forEach((i) => rows[i] && rows[i].classList.add('linked'));
  if (scrollJava && javaLines.length && rows[javaLines[0]]) {
    const row = rows[javaLines[0]];
    const top = row.offsetTop - el.javaView.offsetTop;
    if (top < el.javaView.scrollTop || top > el.javaView.scrollTop + el.javaView.clientHeight - lineHeight) {
      el.javaView.scrollTop = Math.max(0, top - el.javaView.clientHeight / 3);
    }
  }
}

function highlightFromJava(index) {
  if (!state.links) return;
  const cobolLine = state.links.cobolOf[index] || 0;
  if (cobolLine) {
    highlightCobolLine(cobolLine, false);
    scrollEditorTo(cobolLine);
  } else {
    clearLinkHighlight();
  }
}

function setCurrentJavaLine(index) {
  const rows = javaRows();
  if (!rows.length) return;
  const i = Math.max(0, Math.min(rows.length - 1, index));
  rows.forEach((r) => r.classList.remove('current'));
  rows[i].classList.add('current');
  state.currentJavaLine = i;
  const top = rows[i].offsetTop - el.javaView.offsetTop;
  if (top < el.javaView.scrollTop) el.javaView.scrollTop = top;
  if (top + lineHeight > el.javaView.scrollTop + el.javaView.clientHeight) {
    el.javaView.scrollTop = top + lineHeight - el.javaView.clientHeight;
  }
  highlightFromJava(i);
}

function rowIndex(target) {
  const row = target instanceof Element ? target.closest('.jl') : null;
  return row ? Number(row.dataset.line) : -1;
}

function markStale() {
  if (!state.java || state.stale) return;
  state.stale = true;
  state.links = null;
  el.javaStale.hidden = false;
  el.javaView.classList.add('stale');
  clearLinkHighlight();
}

function renderWarnings(warnings) {
  clear(el.warnings);
  el.warnings.hidden = !warnings || warnings.length === 0;
  (warnings || []).forEach((w) => el.warnings.appendChild(node('li', null, w)));
}

// ------------------------------------------------------------------ Summon (translate + explain)

async function summon() {
  const source = el.editor.value;
  const seq = ++state.translateSeq;
  clearError();
  el.summon.disabled = true;
  el.summonLoading.hidden = false;
  el.candle.classList.remove('flicker');
  void el.candle.offsetWidth; // restart the animation
  el.candle.classList.add('flicker');
  startExplain(source);
  const r = await fetchJson('/api/translate', { source });
  if (seq !== state.translateSeq) return;
  el.summon.disabled = false;
  el.summonLoading.hidden = true;
  if (r.ok) {
    state.java = r.data.java;
    state.names = r.data.names || {};
    state.stale = false;
    el.javaStale.hidden = true;
    el.javaView.classList.remove('stale');
    renderJava(state.java);
    state.links = linkJava(state.java);
    renderWarnings(r.data.warnings);
    if (state.explanation) renderExplanation(); // fill in the current Java names
    announce(`Translated to Java class ${r.data.className}.`);
  } else {
    setError(r.data.error, r.data.line || 0, r.data.column || 0);
  }
}

const ORIGIN_TEXT = {
  sample: 'Stored explanation of this bundled sample.',
  cache: 'Explained earlier; served from the cache.',
  model: 'Freshly explained by the model.',
};

function renderExplanation() {
  clear(el.explainBody);
  const data = state.explanation;
  if (!data) return;
  if (data.status !== 'OK') {
    el.explainBody.appendChild(node('p', 'placeholder', data.message || 'Explanation unavailable'));
    return;
  }
  el.explainBody.appendChild(node('p', 'summary', data.summary));
  if (ORIGIN_TEXT[data.origin]) el.explainBody.appendChild(node('p', 'note', ORIGIN_TEXT[data.origin]));
  if (data.paragraphs.length) {
    el.explainBody.appendChild(node('h3', null, 'Paragraphs'));
    const dl = node('dl');
    data.paragraphs.forEach((p) => {
      dl.appendChild(node('dt', null, p.name));
      dl.appendChild(node('dd', null, p.explanation));
    });
    el.explainBody.appendChild(dl);
  }
  const suggestions = Object.entries(data.nameSuggestions || {});
  if (suggestions.length) {
    el.explainBody.appendChild(node('h3', null, 'Name suggestions (display only; the translation keeps its names)'));
    const table = node('table');
    const head = node('tr');
    ['COBOL name', 'Java name now', 'Suggested name'].forEach((h) => head.appendChild(node('th', null, h)));
    const thead = node('thead');
    thead.appendChild(head);
    table.appendChild(thead);
    const tbody = node('tbody');
    suggestions.forEach(([cobol, suggested]) => {
      const tr = node('tr');
      const c = node('td');
      c.appendChild(node('code', null, cobol));
      const now = node('td');
      now.appendChild(node('code', null, Object.prototype.hasOwnProperty.call(state.names, cobol) ? state.names[cobol] : '—'));
      const s = node('td');
      s.appendChild(node('code', null, suggested));
      tr.appendChild(c);
      tr.appendChild(now);
      tr.appendChild(s);
      tbody.appendChild(tr);
    });
    table.appendChild(tbody);
    el.explainBody.appendChild(table);
  }
}

async function startExplain(source) {
  const seq = ++state.explainSeq;
  state.explanation = null;
  clear(el.explainBody);
  el.explainLoading.hidden = false;
  const r = await fetchJson('/api/explain', { source });
  if (seq !== state.explainSeq) return;
  el.explainLoading.hidden = true;
  if (r.ok) {
    state.explanation = r.data;
    renderExplanation();
    announce(r.data.status === 'OK' ? 'Explanation ready.' : r.data.message);
  } else if (r.status === 422) {
    el.explainBody.appendChild(node('p', 'placeholder', 'No explanation: the program did not translate.'));
  } else {
    const wait = r.status === 429 && r.retryAfter ? ` (retry in ${r.retryAfter} s)` : '';
    el.explainBody.appendChild(node('p', 'placeholder', `Explanation unavailable: ${r.data.error}${wait}`));
  }
}

// ------------------------------------------------------------------ Verify

function outputPre(text, diffLine) {
  const pre = node('pre', 'out');
  const lines = String(text).split('\n');
  if (lines.length > 1 && lines[lines.length - 1] === '') lines.pop();
  lines.forEach((line, i) => {
    const span = node('span', i + 1 === diffLine ? 'ol diff' : 'ol', line === '' ? ' ' : line);
    pre.appendChild(span);
  });
  return pre;
}

function failureTable(failures, caption) {
  const table = node('table');
  if (caption) table.appendChild(node('caption', 'visually-hidden', caption));
  const head = node('tr');
  ['Run', 'Input lines', 'Expected (GnuCOBOL)', 'Actual (Java)'].forEach((h) => head.appendChild(node('th', null, h)));
  const thead = node('thead');
  thead.appendChild(head);
  table.appendChild(thead);
  const tbody = node('tbody');
  failures.forEach((f) => {
    const tr = node('tr');
    tr.appendChild(node('td', null, f.run));
    const input = node('td');
    input.appendChild(outputPre(f.input.length ? f.input.join('\n') : '(no input)', 0));
    tr.appendChild(input);
    const expected = node('td');
    expected.appendChild(node('div', 'facts', f.expectedKind));
    expected.appendChild(outputPre(f.expected, f.firstDifferenceLine));
    tr.appendChild(expected);
    const actual = node('td');
    actual.appendChild(node('div', 'facts', f.actualKind));
    actual.appendChild(outputPre(f.actual, f.firstDifferenceLine));
    tr.appendChild(actual);
    tbody.appendChild(tr);
  });
  table.appendChild(tbody);
  return table;
}

function renderVerdict(data) {
  clear(el.verifyResult);
  const line = node('div', 'verdict-line');
  line.appendChild(node('span', `verdict ${data.verdict}`, data.verdict));
  const facts = node('span', 'facts');
  const strong = node('strong', null, `${data.runsMatched} / ${data.runsRequested}`);
  facts.appendChild(strong);
  facts.appendChild(document.createTextNode(' runs matched'));
  line.appendChild(facts);
  line.appendChild(node('span', 'facts', `seed ${data.seed}`));
  if (data.cobcVersion) line.appendChild(node('span', 'facts', data.cobcVersion));
  line.appendChild(node('span', 'facts', `${(data.timings.totalMillis / 1000).toFixed(1)} s`));
  el.verifyResult.appendChild(line);
  if (data.message) el.verifyResult.appendChild(node('p', null, data.message));
  const runs = renderRuns(data.runRecords || []);
  if (runs) el.verifyResult.appendChild(runs);
  if (data.shrunk) {
    el.verifyResult.appendChild(node('h3', 'failure-heading', 'Minimal counterexample'));
    el.verifyResult.appendChild(failureTable([data.shrunk], 'Minimal counterexample'));
  }
  if (data.failures && data.failures.length) {
    el.verifyResult.appendChild(node('h3', 'failure-heading', `Failing runs (first ${data.failures.length})`));
    el.verifyResult.appendChild(failureTable(data.failures, 'Failing runs'));
  }
  if (data.diagnostics) {
    const details = node('details');
    details.appendChild(node('summary', null, 'Diagnostics'));
    details.appendChild(node('pre', null, data.diagnostics));
    el.verifyResult.appendChild(details);
  }
}

// ------------------------------------------------------------------ test cases (every run of a verification)

const OUTCOME_TEXT = {
  MATCHED: 'Matched',
  MISMATCHED: 'Mismatch',
  TIMEOUT: 'Timeout',
  CRASHED: 'Crashed',
  INCONCLUSIVE: 'Inconclusive',
};

// "Failed" uses the comparison, so its count equals the report's mismatch count.
const RUN_FILTERS = [
  { label: 'All', test: () => true },
  { label: 'Failed', test: (r) => r.comparison === 'MISMATCH' },
  { label: 'Timeout', test: (r) => r.outcome === 'TIMEOUT' },
];

function plural(n, word) {
  return `${n} ${word}${n === 1 ? '' : 's'}`;
}

async function copyInput(lines, status) {
  try {
    await navigator.clipboard.writeText(lines.join('\n'));
    status.textContent = 'Copied.';
    announce('Input copied.');
  } catch (e) {
    status.textContent = 'Copy failed: select the input above and copy it.';
  }
}

function outputBlock(label, text, diffLine) {
  const block = node('div', 'run-output');
  block.appendChild(node('div', 'facts', label));
  if (text === null || text === undefined || text === '') {
    block.appendChild(node('p', 'note', '(no output)'));
  } else {
    block.appendChild(outputPre(text, diffLine));
  }
  return block;
}

/** The expanded part of one run; built only when the row is first opened. */
function runBody(r) {
  const body = node('div', 'run-body');
  const head = node('div', 'run-body-head');
  head.appendChild(node('span', 'facts', `Input (${plural(r.inputLines.length, 'line')})`));
  const copy = node('button', 'copy', 'Copy input');
  copy.type = 'button';
  copy.setAttribute('aria-label', `Copy the input of run ${r.index}`);
  const status = node('span', 'facts');
  copy.addEventListener('click', () => copyInput(r.inputLines, status));
  head.appendChild(copy);
  head.appendChild(status);
  body.appendChild(head);
  body.appendChild(r.inputLines.length ? outputPre(r.inputLines.join('\n'), 0) : node('p', 'note', '(no input)'));
  if (r.detailsOmitted) {
    body.appendChild(node('p', 'note',
      'Output not kept: the report reached its 1 MB limit before this run. Verify with fewer runs to see it.'));
    return body;
  }
  if (r.outcome === 'MATCHED') {
    body.appendChild(outputBlock('Output (GnuCOBOL = Java)', r.cobolOutput, 0));
  } else {
    const grid = node('div', 'run-grid');
    const diff = r.firstDifferenceLine || 0;
    grid.appendChild(outputBlock(`GnuCOBOL (${r.cobolKind})`, r.cobolOutput, diff));
    grid.appendChild(outputBlock(`Java (${r.javaKind})`, r.javaOutput, diff));
    body.appendChild(grid);
    if (diff) body.appendChild(node('p', 'note', `First difference at line ${diff}.`));
  }
  if (r.truncated) body.appendChild(node('p', 'note', 'Output cut to the first 100 lines and 4 KB.'));
  body.appendChild(node('p', 'note', `GnuCOBOL ${r.cobolMillis} ms, Java ${r.javaMillis} ms`));
  return body;
}

function runRow(r) {
  const li = node('li', 'run');
  const head = node('button', 'run-head');
  head.type = 'button';
  head.setAttribute('aria-expanded', 'false');
  const outcome = OUTCOME_TEXT[r.outcome] || r.outcome;
  const input = r.inputLines.length ? r.inputLines.join(' \u21b5 ') : '(no input)';
  const spoken = r.inputLines.length ? r.inputLines.join(', ') : 'none';
  head.setAttribute('aria-label', `Run ${r.index}: ${outcome}. Input: ${spoken}`);
  head.appendChild(node('span', 'run-index', `#${r.index}`));
  head.appendChild(node('span', `badge run-${r.outcome}`, outcome));
  head.appendChild(node('span', 'run-input', input));
  li.appendChild(head);
  let body = null;
  head.addEventListener('click', () => {
    const open = head.getAttribute('aria-expanded') !== 'true';
    head.setAttribute('aria-expanded', String(open));
    if (open && !body) {
      body = runBody(r);
      body.id = `run-body-${r.index}`;
      head.setAttribute('aria-controls', body.id);
      li.appendChild(body);
    }
    if (body) body.hidden = !open;
  });
  return li;
}

function buildRunPanel(panel, runs) {
  const truncated = runs.filter((r) => r.truncated).length;
  const omitted = runs.filter((r) => r.detailsOmitted).length;
  if (truncated) {
    panel.appendChild(node('p', 'note',
      `${plural(truncated, 'run')} had output cut to the first 100 lines and 4 KB.`));
  }
  if (omitted) {
    panel.appendChild(node('p', 'note',
      `The report reached its 1 MB limit, so only the input and the outcome are kept for ${plural(omitted, 'run')}.`));
  }
  const filters = node('div', 'run-filters');
  filters.setAttribute('role', 'group');
  filters.setAttribute('aria-label', 'Filter test cases');
  const list = node('ul', 'run-list');
  const buttons = [];
  const show = (filter) => {
    buttons.forEach((p) => p.button.setAttribute('aria-pressed', String(p.filter === filter)));
    clear(list);
    const shown = runs.filter(filter.test);
    shown.forEach((r) => list.appendChild(runRow(r)));
    if (!shown.length) list.appendChild(node('li', 'note run-empty', 'No test cases in this group.'));
  };
  RUN_FILTERS.forEach((filter) => {
    const b = node('button', null, `${filter.label} (${runs.filter(filter.test).length})`);
    b.type = 'button';
    b.addEventListener('click', () => show(filter));
    buttons.push({ button: b, filter });
    filters.appendChild(b);
  });
  panel.appendChild(filters);
  panel.appendChild(list);
  show(RUN_FILTERS[0]);
}

/** A collapsed "Show test cases (N)" toggle; the list is built when it is first opened. */
function renderRuns(runs) {
  if (!runs.length) return null;
  const section = node('div', 'runs');
  const toggle = node('button', 'runs-toggle');
  toggle.type = 'button';
  toggle.setAttribute('aria-expanded', 'false');
  toggle.setAttribute('aria-controls', 'runs-panel');
  const label = (open) => `${open ? 'Hide' : 'Show'} test cases (${runs.length})`;
  toggle.textContent = label(false);
  const panel = node('div', 'runs-panel');
  panel.id = 'runs-panel';
  panel.hidden = true;
  let built = false;
  toggle.addEventListener('click', () => {
    const open = toggle.getAttribute('aria-expanded') !== 'true';
    toggle.setAttribute('aria-expanded', String(open));
    toggle.textContent = label(open);
    if (open && !built) {
      buildRunPanel(panel, runs);
      built = true;
    }
    panel.hidden = !open;
  });
  section.appendChild(toggle);
  section.appendChild(panel);
  return section;
}

const OPERATOR_TEXT = {
  ARITHMETIC: 'an arithmetic operation was swapped',
  DECIMAL_LITERAL: 'a decimal constant was changed',
  COMPARISON: 'a comparison was inverted',
};

/** The haunted line: the translation's original next to the mutated one, above the verdict. */
function renderMutation(mutation, verdict) {
  const box = node('div', 'mutation');
  box.appendChild(node('h3', 'failure-heading',
    `Haunted Java line ${mutation.line}: ${OPERATOR_TEXT[mutation.operator] || mutation.operator}`));
  const grid = node('div', 'mutation-grid');
  const original = node('div');
  original.appendChild(node('div', 'facts', 'Original translation'));
  original.appendChild(node('pre', 'out', mutation.original.trim()));
  const mutated = node('div');
  mutated.appendChild(node('div', 'facts', 'Haunted (what was verified)'));
  const pre = node('pre', 'out');
  pre.appendChild(node('span', 'ol diff', mutation.mutated.trim()));
  mutated.appendChild(pre);
  grid.appendChild(original);
  grid.appendChild(mutated);
  box.appendChild(grid);
  box.appendChild(node('p', null, verdict === 'FAILED'
    ? 'Caught: the haunted Java no longer matches GnuCOBOL, so verification failed, as it should.'
    : 'Not caught on these inputs: this change did not alter the output. Try Haunt again for another line.'));
  return box;
}

function setVerifyBusy(busy) {
  el.verify.disabled = busy;
  el.haunt.disabled = busy;
  el.verifyLoading.hidden = !busy;
}

/** Verify (`haunted` false) or Haunt the Java (`haunted` true). Neither sends any Java to the server. */
async function verify(haunted) {
  const source = el.editor.value;
  const runs = Number(el.runCount.value);
  const seq = ++state.verifySeq;
  setVerifyBusy(true);
  clear(el.verifyResult);
  const r = await fetchJson(haunted ? '/api/haunt' : '/api/verify', { source, runs });
  if (seq !== state.verifySeq) return;
  setVerifyBusy(false);
  if (r.ok) {
    renderVerdict(r.data);
    if (r.data.mutation) {
      el.verifyResult.insertBefore(renderMutation(r.data.mutation, r.data.verdict), el.verifyResult.firstChild);
      announce(r.data.verdict === 'FAILED'
        ? `Haunted line ${r.data.mutation.line} was caught: verification failed.`
        : `Haunted line ${r.data.mutation.line} was not caught on these inputs.`);
    } else {
      announce(`Verification ${r.data.verdict}: ${r.data.runsMatched} of ${r.data.runsRequested} runs matched.`);
    }
  } else if (r.status === 422 && r.data.line > 0) {
    clearError();
    setError(r.data.error, r.data.line, r.data.column || 0);
    el.verifyResult.appendChild(node('p', 'message error', 'Fix the error shown under the COBOL editor, then verify again.'));
  } else if (r.status === 422) {
    el.verifyResult.appendChild(node('p', 'message error', r.data.error));
    announce(r.data.error);
  } else {
    const wait = r.status === 429 && r.retryAfter ? ` (retry in ${r.retryAfter} s)` : '';
    el.verifyResult.appendChild(node('p', 'message error', r.data.error + wait));
    announce(`Verification error: ${r.data.error}`);
  }
}

// ------------------------------------------------------------------ samples

async function loadSample(id) {
  const r = await fetchJson(`/api/samples/${encodeURIComponent(id)}`);
  if (!r.ok) {
    setError(r.data.error, 0, 0);
    return;
  }
  el.editor.value = r.data.source.replace(/\r\n/g, '\n');
  el.editor.scrollTop = 0;
  const sample = state.samples.find((s) => s.id === id);
  el.description.textContent = sample ? sample.description : '';
  clearError();
  renderGutter();
  markStale();
}

async function loadSamples() {
  const r = await fetchJson('/api/samples');
  if (!r.ok || !Array.isArray(r.data)) {
    setError(`Could not load the samples: ${r.data.error || 'unexpected response'}`, 0, 0);
    renderGutter();
    return;
  }
  state.samples = r.data;
  clear(el.select);
  state.samples.forEach((s) => {
    const option = node('option', null, s.title);
    option.value = s.id;
    el.select.appendChild(option);
  });
  if (state.samples.length) await loadSample(state.samples[0].id);
}

// ------------------------------------------------------------------ events

function onEditorInput() {
  renderGutter();
  if (state.errorMark) clearError();
  markStale();
}

function onEditorCaret() {
  if (!state.links) {
    highlightCobolLine(caretLine(), false);
    return;
  }
  highlightCobolLine(caretLine(), true);
}

el.editor.addEventListener('input', onEditorInput);
el.editor.addEventListener('scroll', syncScroll);
el.editor.addEventListener('click', onEditorCaret);
el.editor.addEventListener('keyup', (e) => {
  if (e.key.startsWith('Arrow') || e.key === 'Home' || e.key === 'End' || e.key.startsWith('Page')) onEditorCaret();
});
el.editor.addEventListener('mousemove', (e) => {
  if (!state.links) return;
  const rect = el.editor.getBoundingClientRect();
  const y = e.clientY - rect.top + el.editor.scrollTop - paddingTop;
  const line = Math.floor(y / lineHeight) + 1;
  if (line >= 1 && line <= editorLines().length && !highlightedCobol.has(line)) highlightCobolLine(line, true);
});

el.javaView.addEventListener('mouseover', (e) => {
  const i = rowIndex(e.target);
  if (i >= 0) highlightFromJava(i);
});
el.javaView.addEventListener('click', (e) => {
  const i = rowIndex(e.target);
  if (i >= 0) setCurrentJavaLine(i);
});
el.javaView.addEventListener('keydown', (e) => {
  if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return;
  e.preventDefault();
  const next = state.currentJavaLine < 0 ? 0 : state.currentJavaLine + (e.key === 'ArrowDown' ? 1 : -1);
  setCurrentJavaLine(next);
});

el.summon.addEventListener('click', summon);
el.verify.addEventListener('click', () => verify(false));
el.haunt.addEventListener('click', () => verify(true));
el.select.addEventListener('change', () => loadSample(el.select.value));
window.addEventListener('resize', () => { measureEditor(); syncScroll(); });

measureEditor();
renderGutter();
loadSamples();
