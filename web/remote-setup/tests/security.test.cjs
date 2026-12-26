const { test } = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");
const cryptoLib = require("../crypto.js");

async function makeTvKeyPair() {
  const keyPair = await globalThis.crypto.subtle.generateKey(
    { name: "ECDH", namedCurve: "P-256" },
    false,
    ["deriveBits"],
  );
  const rawPublic = new Uint8Array(
    await globalThis.crypto.subtle.exportKey("raw", keyPair.publicKey),
  );
  const publicKey = cryptoLib.bytesToBase64Url(rawPublic);
  const fingerprint = await cryptoLib.computePublicKeyFingerprint(rawPublic);
  return { keyPair, rawPublic, publicKey, fingerprint };
}

function createFakeFormData(entries) {
  return class FakeFormData {
    constructor() {
      this._map = new Map(Object.entries(entries));
    }
    get(key) {
      return this._map.has(key) ? this._map.get(key) : null;
    }
  };
}

function load({
  search = "",
  hash = "",
  disableForTest = false,
  fetchImpl = null,
  formValues = {},
  cryptoOverride = null,
} = {}) {
  const elements = new Map();
  const element = (key) => {
    if (!elements.has(key)) {
      const classes = new Set();
      elements.set(key, {
        value: "",
        checked: false,
        hidden: false,
        disabled: false,
        dataset: {},
        textContent: "",
        className: "",
        files: [],
        listeners: {},
        reset() {},
        setAttribute() {},
        classList: {
          add(name) { classes.add(name); },
          toggle(name, force) {
            if (force === undefined) {
              if (classes.has(name)) classes.delete(name);
              else classes.add(name);
            } else if (force) {
              classes.add(name);
            } else {
              classes.delete(name);
            }
          },
          contains(name) { return classes.has(name); },
        },
        addEventListener(event, handler) {
          this.listeners[event] = handler;
        },
        querySelectorAll() {
          return [];
        },
      });
    }
    return elements.get(key);
  };

  const controls = [
    "#pairingCode",
    "#submitButton",
    "#m3uFile",
  ].map(element);

  const requests = [];
  const logs = [];

  const wrappedFetch = async (url, init) => {
    requests.push({ url, init });
    if (fetchImpl) return fetchImpl(url, init);
    throw new TypeError("synthetic-private-pairing-code-and-password");
  };

  const context = vm.createContext({
    window: { location: { search, hash } },
    IdealPlayerCrypto: cryptoOverride ?? cryptoLib,
    URLSearchParams,
    URL,
    Blob,
    FormData: createFakeFormData(formValues),
    console: {
      error(...args) {
        logs.push(args.join(" "));
      },
      warn(...args) {
        logs.push(args.join(" "));
      },
      log(...args) {
        logs.push(args.join(" "));
      },
    },
    setTimeout(fn) {
      if (disableForTest) {
        throw new Error("disabled flow must not start a timer");
      }
      return fn;
    },
    clearTimeout() {},
    document: {
      querySelector: element,
      querySelectorAll(selector) {
        return selector.startsWith("#setupForm") ? controls : [];
      },
    },
    fetch: wrappedFetch,
  });

  let source = fs.readFileSync(path.join(__dirname, "../app.js"), "utf8");
  if (disableForTest) {
    source = source.replace(
      "const REMOTE_SETUP_ENABLED = true;",
      "const REMOTE_SETUP_ENABLED = false;",
    );
  }
  vm.runInContext(source, context);
  return { context, element, controls, logs, requests };
}

test("network failure diagnostics never log raw errors or pairing credentials", async () => {
  const page = load();
  page.element("#pairingCode").value = "A7K9Q2BC";
  await vm.runInContext('fetchPairingKey("A7K9Q2BC")', page.context);
  assert.equal(page.requests.length, 1);
  assert.deepEqual(page.logs, ["Eşleşme kontrolü başarısız."]);
  assert.equal(page.element("#resultTitle").textContent, "Bağlantı hatası");
});

test("api query injection cannot redirect requests away from same-origin /api/v2", async () => {
  const tv = await makeTvKeyPair();
  const page = load({
    search: "?code=A7K9Q2BC&api=https%3A%2F%2Fattacker.example.test",
    hash: `#k=${tv.publicKey}`,
    fetchImpl: async () =>
      new Response(JSON.stringify({ publicKey: tv.publicKey }), { status: 200 }),
  });

  await vm.runInContext("setup.keyFetchPromise", page.context);
  assert.equal(page.requests.length, 1);
  assert.equal(page.requests[0].url, "/api/v2/pairings/A7K9Q2BC/key");
  assert.equal(page.requests[0].init.credentials, "omit");
  assert.equal(page.requests[0].init.cache, "no-store");
  assert.equal(page.requests[0].init.referrerPolicy, "no-referrer");
});

test("credential-bearing and insecure URLs are rejected", () => {
  const page = load();
  for (const url of [
    "https://user:synthetic@example.test",
    "http://example.test",
    "javascript:alert(1)",
  ]) {
    page.context.testUrl = url;
    assert.equal(vm.runInContext("normalizeApiBaseUrl(testUrl)", page.context), "");
  }
  for (const url of [
    "https://user:synthetic@provider.example.test/list.m3u",
    "javascript:alert(1)",
    "file:///etc/passwd",
  ]) {
    page.context.testUrl = url;
    assert.equal(vm.runInContext("isUrlLike(testUrl)", page.context), false);
  }
});

test("QR flow verifies #k= against server /key and submits encrypted v2 envelope without plaintext secrets", async () => {
  const tv = await makeTvKeyPair();
  let submittedEnvelope = null;

  const page = load({
    search: "?code=A7K9Q2BC",
    hash: `#k=${tv.publicKey}`,
    formValues: {
      name: "Salon Listesi",
      serverUrl: "https://portal.example.test",
      username: "synthetic_user",
      password: "synthetic-secret-value",
      epgUrl: "https://epg.example.test/guide.xml",
      rememberOnStart: "on",
      epgAutoSync: "on",
    },
    fetchImpl: async (url, init) => {
      if (url === "/api/v2/pairings/A7K9Q2BC/key" && init.method === "GET") {
        return new Response(JSON.stringify({ publicKey: tv.publicKey }), { status: 200 });
      }
      if (url === "/api/v2/pairings/A7K9Q2BC/payload" && init.method === "POST") {
        assert.ok(!init.body.includes("synthetic-secret-value"));
        assert.ok(!init.body.includes("portal.example.test"));
        submittedEnvelope = JSON.parse(init.body);
        return new Response(JSON.stringify({ status: "ready" }), { status: 200 });
      }
      throw new Error(`Unexpected fetch: ${init.method} ${url}`);
    },
  });

  await vm.runInContext("setup.keyFetchPromise", page.context);
  assert.equal(page.element("#fingerprintValue").textContent, tv.fingerprint);
  assert.equal(page.element("#fingerprintConfirmRow").hidden, true);

  await page.element("#setupForm").listeners.submit({ preventDefault() {} });

  assert.ok(submittedEnvelope);
  const decrypted = await cryptoLib.decryptEnvelope(
    submittedEnvelope,
    tv.keyPair.privateKey,
    "A7K9Q2BC",
  );
  assert.equal(decrypted.version, 2);
  assert.equal(decrypted.source, "connected-idealplayer");
  assert.equal(decrypted.pairingCode, "A7K9Q2BC");
  assert.equal(decrypted.playlist.name, "Salon Listesi");
  assert.equal(decrypted.playlist.serverUrl, "https://portal.example.test");
  assert.equal(decrypted.playlist.password, "synthetic-secret-value");
  assert.match(page.element("#resultTitle").textContent, /şifreli olarak gönderildi/);
});

test("QR flow refuses to continue if #k= differs from server /key", async () => {
  const tvReal = await makeTvKeyPair();
  const tvMitm = await makeTvKeyPair();

  const page = load({
    search: "?code=A7K9Q2BC",
    hash: `#k=${tvReal.publicKey}`,
    formValues: {
      name: "Salon Listesi",
      serverUrl: "https://portal.example.test",
      username: "synthetic_user",
      password: "synthetic-secret-value",
    },
    fetchImpl: async (url, init) => {
      if (url === "/api/v2/pairings/A7K9Q2BC/key" && init.method === "GET") {
        return new Response(JSON.stringify({ publicKey: tvMitm.publicKey }), { status: 200 });
      }
      throw new Error(`Must not submit payload on key mismatch: ${init.method} ${url}`);
    },
  });

  await vm.runInContext("setup.keyFetchPromise", page.context);
  assert.equal(page.element("#submitButton").disabled, true);
  assert.equal(page.element("#pairingState").textContent, "Anahtar Hatası");

  await page.element("#setupForm").listeners.submit({ preventDefault() {} });
  assert.equal(page.requests.length, 1); // Only GET /key, zero POST /payload
  assert.match(page.element("#resultText").textContent, /uyuşmuyor/);
});

test("manual entry displays fingerprint and blocks submission until user confirms it", async () => {
  const tv = await makeTvKeyPair();
  let submitted = false;

  const page = load({
    search: "",
    hash: "",
    formValues: {
      name: "Salon Listesi",
      serverUrl: "https://portal.example.test",
      username: "synthetic_user",
      password: "synthetic-secret-value",
    },
    fetchImpl: async (url, init) => {
      if (url === "/api/v2/pairings/A7K9Q2BC/key" && init.method === "GET") {
        return new Response(JSON.stringify({ publicKey: tv.publicKey }), { status: 200 });
      }
      if (url === "/api/v2/pairings/A7K9Q2BC/payload" && init.method === "POST") {
        submitted = true;
        return new Response(JSON.stringify({ status: "ready" }), { status: 200 });
      }
      throw new Error(`Unexpected fetch: ${init.method} ${url}`);
    },
  });

  page.element("#pairingCode").value = "A7K9Q2BC";
  await vm.runInContext('fetchPairingKey("A7K9Q2BC")', page.context);

  assert.equal(page.element("#fingerprintValue").textContent, tv.fingerprint);
  assert.equal(page.element("#fingerprintConfirmRow").hidden, false);

  // Attempt submit without checking confirmation box -> must be blocked
  await page.element("#setupForm").listeners.submit({ preventDefault() {} });
  assert.equal(submitted, false);
  assert.match(page.element("#resultText").textContent, /parmak izini onaylayın/);

  // Confirm fingerprint -> submit succeeds
  page.element("#fingerprintConfirm").checked = true;
  await page.element("#setupForm").listeners.submit({ preventDefault() {} });
  assert.equal(submitted, true);
});

test("Turkish error states map cleanly for expired (410), already used (409), and too large (413)", async () => {
  const tv = await makeTvKeyPair();

  // Expired on key fetch
  const expiredPage = load({
    search: "?code=A7K9Q2BC",
    fetchImpl: async () => new Response(JSON.stringify({ error: "pairing_expired" }), { status: 410 }),
  });
  await vm.runInContext("setup.keyFetchPromise", expiredPage.context);
  assert.equal(expiredPage.element("#pairingState").textContent, "Süre Doldu");
  assert.match(expiredPage.element("#resultTitle").textContent, /süresi doldu/);

  // Already used on submit
  const usedPage = load({
    search: "?code=A7K9Q2BC",
    hash: `#k=${tv.publicKey}`,
    formValues: {
      name: "Salon",
      serverUrl: "https://portal.example.test",
      username: "user",
      password: "synthetic-password",
    },
    fetchImpl: async (url, init) => {
      if (init.method === "GET") {
        return new Response(JSON.stringify({ publicKey: tv.publicKey }), { status: 200 });
      }
      return new Response(JSON.stringify({ error: "pairing_already_used" }), { status: 409 });
    },
  });
  await vm.runInContext("setup.keyFetchPromise", usedPage.context);
  await usedPage.element("#setupForm").listeners.submit({ preventDefault() {} });
  assert.equal(usedPage.element("#pairingState").textContent, "Kullanıldı");
  assert.match(usedPage.element("#resultTitle").textContent, /zaten kullanıldı/);

  // Too large (413) on submit
  const largePage = load({
    search: "?code=A7K9Q2BC",
    hash: `#k=${tv.publicKey}`,
    formValues: {
      name: "Salon",
      serverUrl: "https://portal.example.test",
      username: "user",
      password: "synthetic-password",
    },
    fetchImpl: async (url, init) => {
      if (init.method === "GET") {
        return new Response(JSON.stringify({ publicKey: tv.publicKey }), { status: 200 });
      }
      return new Response(JSON.stringify({ error: "payload_too_large" }), { status: 413 });
    },
  });
  await vm.runInContext("setup.keyFetchPromise", largePage.context);
  await largePage.element("#setupForm").listeners.submit({ preventDefault() {} });
  assert.match(largePage.element("#resultTitle").textContent, /Veri çok büyük/);
});

test("a rate limited key check is repeated on the next submit instead of staying stuck", async () => {
  const tv = await makeTvKeyPair();
  let limited = true;
  const page = load({
    search: "?code=A7K9Q2BC",
    hash: `#k=${tv.publicKey}`,
    formValues: {
      name: "Salon",
      serverUrl: "https://portal.example.test",
      username: "user",
      password: "synthetic-password",
    },
    fetchImpl: async (url, init) => {
      if (limited) return new Response("", { status: 429 });
      if (init.method === "GET") {
        return new Response(JSON.stringify({ publicKey: tv.publicKey }), { status: 200 });
      }
      return new Response(JSON.stringify({ status: "ready" }), { status: 200 });
    },
  });
  await vm.runInContext("setup.keyFetchPromise", page.context);
  assert.equal(page.element("#pairingState").textContent, "Çok Fazla İstek");

  limited = false;
  await page.element("#setupForm").listeners.submit({ preventDefault() {} });
  assert.equal(page.element("#pairingState").textContent, "Gönderildi");
});

test("editing pairing code manually drops QR fragment binding and requires fingerprint confirmation", async () => {
  const tvQr = await makeTvKeyPair();
  const tvOther = await makeTvKeyPair();

  const page = load({
    search: "?code=A7K9Q2BC",
    hash: `#k=${tvQr.publicKey}`,
    fetchImpl: async (url) => {
      if (url === "/api/v2/pairings/A7K9Q2BC/key") {
        return new Response(JSON.stringify({ publicKey: tvQr.publicKey }), { status: 200 });
      }
      if (url === "/api/v2/pairings/B8M3P4CD/key") {
        return new Response(JSON.stringify({ publicKey: tvOther.publicKey }), { status: 200 });
      }
      throw new Error(`Unexpected fetch: ${url}`);
    },
  });

  await vm.runInContext("setup.keyFetchPromise", page.context);
  assert.equal(page.element("#fingerprintConfirmRow").hidden, true);

  // User manually types a different pairing code
  page.element("#pairingCode").value = "B8M3P4CD";
  await vm.runInContext('fetchPairingKey("B8M3P4CD")', page.context);
  assert.equal(page.element("#fingerprintValue").textContent, tvOther.fingerprint);
  assert.equal(page.element("#fingerprintConfirmRow").hidden, false);
});

test("client rejects compressed ciphertext larger than 4 MB before sending POST", async () => {
  const tv = await makeTvKeyPair();
  let postCount = 0;

  // Reject directly in cryptoLib when compressedBytes > 4 MB
  const hugeCompressed = new Uint8Array(cryptoLib.MAX_CIPHERTEXT_BYTES + 1);
  await assert.rejects(
    cryptoLib.encryptPayload(
      { version: 2, source: "connected-idealplayer", pairingCode: "A7K9Q2BC", playlist: {} },
      tv.publicKey,
      "A7K9Q2BC",
      { compressedBytes: hugeCompressed },
    ),
    (err) => err && err.code === "CIPHERTEXT_TOO_LARGE",
  );

  // And verify app.js surfaces the clear Turkish error without sending POST
  const page = load({
    search: "?code=A7K9Q2BC",
    hash: `#k=${tv.publicKey}`,
    formValues: {
      name: "Salon",
      serverUrl: "https://portal.example.test",
      username: "user",
      password: "synthetic-password",
    },
    cryptoOverride: {
      ...cryptoLib,
      async encryptPayload() {
        const err = new Error("Sıkıştırılmış veri 4 MB sınırını aşıyor.");
        err.code = "CIPHERTEXT_TOO_LARGE";
        throw err;
      },
    },
    fetchImpl: async (url, init) => {
      if (init.method === "GET") {
        return new Response(JSON.stringify({ publicKey: tv.publicKey }), { status: 200 });
      }
      postCount += 1;
      return new Response(JSON.stringify({ status: "ready" }), { status: 200 });
    },
  });
  await vm.runInContext("setup.keyFetchPromise", page.context);
  await page.element("#setupForm").listeners.submit({ preventDefault() {} });
  assert.equal(postCount, 0);
  assert.equal(page.element("#resultTitle").textContent, "Veri çok büyük");
  assert.match(page.element("#resultText").textContent, /4 MB/);
});

test("disabled setup flag rejects submit and key fetches with zero network requests", async () => {
  const page = load({ search: "?code=A7K9Q2BC", disableForTest: true });
  assert.ok(page.controls.every((control) => control.disabled));
  assert.match(page.element("#resultTitle").textContent, /kullanılamıyor/);
  await page.element("#setupForm").listeners.submit({ preventDefault() {} });
  await vm.runInContext('fetchPairingKey("A7K9Q2BC")', page.context);
  assert.equal(page.requests.length, 0);
});
