const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');

function load(search, enableForTest = false) {
  const elements = new Map();
  const element = (key) => {
    if (!elements.has(key)) elements.set(key, {
      value: '', dataset: {}, disabled: false, textContent: '', listeners: {},
      classList: { add() {}, toggle() {} },
      addEventListener(event, handler) { this.listeners[event] = handler; },
      querySelectorAll() { return []; },
    });
    return elements.get(key);
  };
  const controls = ['#pairingCode', '#password', '#serverUrl', '#submitButton', '#m3uFile', '#copyPayload'].map(element);
  let requests = 0;
  let clipboardWrites = 0;
  const logs = [];
  const context = vm.createContext({
    window: { location: { search } }, URLSearchParams, URL, Blob,
    console: { error(...args) { logs.push(args.join(' ')); } },
    setTimeout() { throw new Error('disabled flow must not start a polling timer'); }, clearTimeout() {},
    document: { querySelector: element, querySelectorAll(selector) { return selector.startsWith('#setupForm') ? controls : []; } },
    fetch() { requests++; throw new Error('synthetic-private-pairing-code-and-password'); },
    navigator: { clipboard: { async writeText() { clipboardWrites++; } } },
  });
  let source = fs.readFileSync(path.join(__dirname, '../app.js'), 'utf8');
  // Exercise the dormant failure handler without enabling the shipped service.
  if (enableForTest) source = source.replace('const REMOTE_SETUP_ENABLED = false;', 'const REMOTE_SETUP_ENABLED = true;');
  vm.runInContext(source, context);
  return { context, element, controls, logs, requests: () => requests, clipboardWrites: () => clipboardWrites };
}

test('network failure diagnostics never log raw errors or pairing credentials', async () => {
  const page = load('', true);
  page.element('#pairingCode').value = 'A7K9Q2BC';
  await vm.runInContext('checkPairingStatusDb()', page.context);
  assert.equal(page.requests(), 1);
  assert.deepEqual(page.logs, ['Eşleşme kontrolü başarısız.']);
});

test('api query injection cannot change the fixed production credential destination', () => {
  const page = load('?code=A7K9Q2BC&api=https%3A%2F%2Fattacker.example.test');
  assert.equal(vm.runInContext('apiBaseUrl === DEFAULT_API_BASE_URL', page.context), true);
  assert.equal(page.requests(), 0);
});

test('disabled setup rejects submit, repeated status polls and clipboard export without secrets leaving the page', async () => {
  const page = load('?code=A7K9Q2BC');
  assert.ok(page.controls.every(control => control.disabled));
  assert.match(page.element('#resultTitle').textContent, /kullanılamıyor/);
  await page.element('#setupForm').listeners.submit({ preventDefault() {} });
  await vm.runInContext('checkPairingStatusDb()', page.context);
  await vm.runInContext('checkPairingStatusDb()', page.context);
  await page.element('#copyPayload').listeners.click();
  assert.equal(page.requests(), 0);
  assert.equal(page.clipboardWrites(), 0);
});

test('credential-bearing and insecure API URLs are rejected', () => {
  const page = load('');
  for (const url of ['https://user:synthetic@example.test', 'http://example.test', 'javascript:alert(1)']) {
    page.context.testUrl = url;
    assert.equal(vm.runInContext('normalizeApiBaseUrl(testUrl)', page.context), '');
  }
});
