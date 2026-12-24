'use strict';
// Every value from the server is written as text (textContent), never as HTML: displays can come from
// user-supplied release files and messages repeat the user's input.
const result = document.getElementById('result');
const forms = [...document.querySelectorAll('form')];
let conceptMapGroups = [];
let latest = 0;

function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  if (className) node.className = className;
  return node;
}

async function fhir(path) {
  const response = await fetch(path, { headers: { Accept: 'application/fhir+json' } });
  const body = await response.json();
  return { ok: response.ok, status: response.status, body };
}

function table(headings, rows) {
  const t = el('table');
  const head = t.createTHead().insertRow();
  headings.forEach(h => head.appendChild(el('th', h)).scope = 'col');
  const body = t.createTBody();
  rows.forEach(row => {
    const tr = body.insertRow();
    row.forEach(cell => tr.insertCell().textContent = cell ?? '');
  });
  const wrap = el('div', undefined, 'scroll');
  wrap.appendChild(t);
  return wrap;
}

const value = p => p.valueBoolean ?? p.valueString ?? p.valueCode ?? p.valueUri;

function summary({ ok, status, body }) {
  if (!ok) {
    const issues = (body.issue ?? []).map(i => i.diagnostics).filter(Boolean).join(' ');
    return [el('p', `Error ${status}. ${issues}`, 'status bad')];
  }
  if (body.resourceType === 'ValueSet') {
    const contains = body.expansion.contains ?? [];
    return [
      el('p', `${body.expansion.total} concepts, ${contains.length} shown`, 'status'),
      table(['Code', 'Display', 'System'], contains.map(c => [c.code, c.display, c.system])),
    ];
  }
  const params = body.parameter ?? [];
  const get = name => { const p = params.find(x => x.name === name); return p && value(p); };
  const matches = params.filter(p => p.name === 'match').map(m => Object.fromEntries(m.part.map(p => [p.name, p])));
  const outcome = get('result');
  const nodes = [];
  if (outcome !== undefined) {
    const text = [outcome ? 'Result: true' : 'Result: false', get('message'), get('display')].filter(Boolean).join('. ');
    nodes.push(el('p', text, `status ${outcome ? 'ok' : 'bad'}`));
  } else {
    nodes.push(table(['Name', 'Value'], params.map(p => [p.name, String(value(p))])));
  }
  if (matches.length) {
    nodes.push(table(['Code', 'Display', 'System', 'Equivalence', 'Comment'], matches.map(m => [
      m.concept.valueCoding.code, m.concept.valueCoding.display, m.concept.valueCoding.system,
      m.equivalence && value(m.equivalence), m.comment && value(m.comment),
    ])));
  }
  return nodes;
}

function requestPath(form) {
  const data = Object.fromEntries(new FormData(form));
  const query = params => '?' + new URLSearchParams(Object.entries(params).filter(([, v]) => v));
  const { system, code, display } = data;
  switch (form.id) {
    case 'lookup': return 'fhir/CodeSystem/$lookup' + query({ system, code });
    case 'validate': return data.scope === 'CodeSystem'
      ? 'fhir/CodeSystem/$validate-code' + query({ url: system, code, display })
      : 'fhir/ValueSet/$validate-code' + query({ url: data.scope, system, code, display });
    case 'expand': return 'fhir/ValueSet/$expand' + query({ url: data.url, filter: data.filter, count: data.count });
    default: return 'fhir/ConceptMap/$translate' + query({ system, code, reverse: data.reverse ? 'true' : '' });
  }
}

async function submit(event) {
  event.preventDefault();
  const path = requestPath(event.target);
  const mine = ++latest; // a slower, older answer must not overwrite a newer one
  result.replaceChildren(el('p', 'Loading…', 'status'));
  try {
    const response = await fhir(path);
    if (mine !== latest) return;
    const details = el('details');
    details.append(el('summary', 'Response JSON'), el('pre', JSON.stringify(response.body, null, 2)));
    result.replaceChildren(...summary(response), el('p', `GET ${path}`, 'request'), details);
  } catch (error) {
    if (mine === latest) result.replaceChildren(el('p', `Request failed: ${error.message}`, 'status bad'));
  }
}

function showTab() {
  const active = forms.find(f => '#' + f.id === location.hash) ?? forms[0];
  forms.forEach(f => f.hidden = f !== active);
  document.querySelectorAll('nav a').forEach(a => a.hash === '#' + active.id
    ? a.setAttribute('aria-current', 'page')
    : a.removeAttribute('aria-current'));
  latest++;
  result.replaceChildren();
}

function fill(select, options) {
  select.append(...options.sort((a, b) => a[1].localeCompare(b[1])).map(([value, label]) => new Option(label, value)));
}

function fillSourceSystems() {
  const form = document.getElementById('translate');
  const key = form.reverse.checked ? 'target' : 'source';
  form.system.replaceChildren();
  fill(form.system, [...new Set(conceptMapGroups.map(g => g[key]))].map(s => [s, s]));
}

async function load() {
  const resources = async type => {
    const { ok, body } = await fhir('fhir/' + type);
    if (!ok) throw new Error(`cannot list ${type}`);
    return (body.entry ?? []).map(e => e.resource);
  };
  const [codeSystems, valueSets, conceptMaps] =
    await Promise.all(['CodeSystem', 'ValueSet', 'ConceptMap'].map(resources));
  document.querySelectorAll('[data-source=codesystems]')
    .forEach(s => fill(s, codeSystems.map(c => [c.url, `${c.title} (${c.version})`])));
  fill(document.querySelector('[data-source=valuesets]'), valueSets.map(v => [v.url, v.title ?? v.url]));
  fill(document.querySelector('#validate [name=scope]'), valueSets.map(v => [v.url, v.title ?? v.url]));
  const example = valueSets.find(v => v.id === 'lab-diabetes');
  if (example) document.querySelector('[data-source=valuesets]').value = example.url;
  // the code systems come in no particular order; the example codes are LOINC
  document.querySelectorAll('[data-source=codesystems]').forEach(s => s.value = 'http://loinc.org');
  conceptMapGroups = conceptMaps.flatMap(m => m.group ?? []);
  fillSourceSystems();
}

forms.forEach(f => f.addEventListener('submit', submit));
document.querySelector('[name=reverse]').addEventListener('change', event => {
  fillSourceSystems();
  document.querySelector('#translate [name=code]').value = event.target.checked ? '4548-4' : 'HBA1C';
});
window.addEventListener('hashchange', showTab);
showTab();
load().catch(error => result.replaceChildren(el('p', `Could not load the lists: ${error.message}`, 'status bad')));
