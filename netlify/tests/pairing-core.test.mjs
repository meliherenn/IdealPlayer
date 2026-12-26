import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash, randomBytes } from "node:crypto";
import { readFileSync } from "node:fs";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import { createRequire } from "node:module";

import {
  MAX_CIPHERTEXT_BYTES,
  MAX_READY_DOWNLOADS,
  PAIRING_TTL_MS,
  createMemoryPairingStore,
  handlePairingRequest,
  purgeExpiredPairings,
} from "../lib/pairing-core.mjs";

const require = createRequire(import.meta.url);
const cryptoLib = require("../../web/remote-setup/crypto.js");

const __dirname = dirname(fileURLToPath(import.meta.url));
const VECTOR_PATH = resolve(__dirname, "../../app/src/test/resources/connected_setup_v2_vector.json");

async function generateTvIdentity() {
  const keyPair = await globalThis.crypto.subtle.generateKey(
    { name: "ECDH", namedCurve: "P-256" },
    false,
    ["deriveBits"],
  );
  const rawPublic = new Uint8Array(await globalThis.crypto.subtle.exportKey("raw", keyPair.publicKey));
  const publicKey = Buffer.from(rawPublic).toString("base64url");
  const claimSecretBytes = randomBytes(32);
  const claimSecret = claimSecretBytes.toString("base64url");
  const claimHash = createHash("sha256").update(claimSecretBytes).digest("base64url");
  return { keyPair, rawPublic, publicKey, claimSecret, claimHash };
}

function makeRequest(path, init = {}) {
  return new Request(`https://idealplayer.netlify.app${path}`, init);
}

test("full v2 lifecycle: open, key fetch, submit once, poll, decrypt, and delete ACK", async () => {
  const store = createMemoryPairingStore();
  let nowMs = Date.parse("2026-12-08T12:00:00.000Z");
  const now = () => nowMs;
  const tv = await generateTvIdentity();
  const code = "A7K9Q2BC";

  // 1. TV opens pairing
  const openRes = await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code, publicKey: tv.publicKey, claimHash: tv.claimHash }),
    }),
    store,
    { now },
  );
  assert.equal(openRes.status, 201);
  assert.equal(openRes.headers.get("cache-control"), "no-store");
  assert.equal(openRes.headers.get("access-control-allow-origin"), null);
  const openBody = await openRes.json();
  assert.equal(openBody.status, "pending");
  assert.equal(Date.parse(openBody.expiresAt), nowMs + PAIRING_TTL_MS);

  // 2. TV polls while pending
  const pendingPollRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}`, {
      method: "GET",
      headers: { Authorization: `Bearer ${tv.claimSecret}` },
    }),
    store,
    { now },
  );
  assert.equal(pendingPollRes.status, 200);
  assert.deepEqual(await pendingPollRes.json(), { status: "pending" });

  // 3. Web fetches public key
  const keyRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/key`, { method: "GET" }),
    store,
    { now },
  );
  assert.equal(keyRes.status, 200);
  assert.equal(keyRes.headers.get("cache-control"), "no-store");
  assert.deepEqual(await keyRes.json(), { publicKey: tv.publicKey });

  // 4. Web encrypts payload and submits once
  const payload = {
    version: 2,
    source: "connected-idealplayer",
    pairingCode: code,
    playlist: {
      name: "Test List",
      type: "m3u",
      url: "https://provider.example.test/list.m3u",
      epgUrl: "",
      rememberOnStart: true,
      epgAutoSync: true,
    },
  };
  const envelope = await cryptoLib.encryptPayload(payload, tv.publicKey, code);
  const submitRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/payload`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(envelope),
    }),
    store,
    { now },
  );
  assert.equal(submitRes.status, 200);
  assert.deepEqual(await submitRes.json(), { status: "ready" });

  // 5. Second submit returns 409; /key also returns 409 once no longer pending
  const duplicateSubmitRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/payload`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(envelope),
    }),
    store,
    { now },
  );
  assert.equal(duplicateSubmitRes.status, 409);

  const keyAfterSubmitRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/key`, { method: "GET" }),
    store,
    { now },
  );
  assert.equal(keyAfterSubmitRes.status, 409);

  // 6. TV polls and gets encrypted envelope, then decrypts it
  const readyPollRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}`, {
      method: "GET",
      headers: { Authorization: `Bearer ${tv.claimSecret}` },
    }),
    store,
    { now },
  );
  assert.equal(readyPollRes.status, 200);
  const readyBody = await readyPollRes.json();
  assert.equal(readyBody.status, "ready");
  assert.deepEqual(readyBody.envelope, envelope);

  const decrypted = await cryptoLib.decryptEnvelope(readyBody.envelope, tv.keyPair.privateKey, code);
  assert.deepEqual(decrypted, payload);

  // Record remains until DELETE ACK
  assert.ok(await store.getWithEtag(code));

  // 7. TV ACKs with DELETE
  const deleteRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${tv.claimSecret}` },
    }),
    store,
    { now },
  );
  assert.equal(deleteRes.status, 204);
  assert.equal(deleteRes.headers.get("cache-control"), "no-store");
  assert.equal(store.size(), 0);

  // Subsequent poll returns 404
  const afterDeleteRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}`, {
      method: "GET",
      headers: { Authorization: `Bearer ${tv.claimSecret}` },
    }),
    store,
    { now },
  );
  assert.equal(afterDeleteRes.status, 404);
});

test("duplicate open returns 409 while active, succeeds after expiry", async () => {
  const store = createMemoryPairingStore();
  let nowMs = Date.parse("2026-12-08T12:00:00.000Z");
  const now = () => nowMs;
  const tv1 = await generateTvIdentity();
  const tv2 = await generateTvIdentity();
  const code = "B8M3P4CD";

  const first = await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code, publicKey: tv1.publicKey, claimHash: tv1.claimHash }),
    }),
    store,
    { now },
  );
  assert.equal(first.status, 201);

  const duplicate = await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code, publicKey: tv2.publicKey, claimHash: tv2.claimHash }),
    }),
    store,
    { now },
  );
  assert.equal(duplicate.status, 409);

  // Advance past 10-minute TTL
  nowMs += PAIRING_TTL_MS + 1;
  const reopened = await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code, publicKey: tv2.publicKey, claimHash: tv2.claimHash }),
    }),
    store,
    { now },
  );
  assert.equal(reopened.status, 201);
});

test("poll and delete return identical 404 for missing claim, wrong claim, unknown code, and expired code", async () => {
  const store = createMemoryPairingStore();
  let nowMs = Date.parse("2026-12-08T12:00:00.000Z");
  const now = () => nowMs;
  const tv = await generateTvIdentity();
  const wrongClaim = randomBytes(32).toString("base64url");
  const code = "C9N4R5EF";

  await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code, publicKey: tv.publicKey, claimHash: tv.claimHash }),
    }),
    store,
    { now },
  );

  const cases = [
    await handlePairingRequest(makeRequest(`/api/v2/pairings/${code}`, { method: "GET" }), store, { now }),
    await handlePairingRequest(
      makeRequest(`/api/v2/pairings/${code}`, {
        method: "GET",
        headers: { Authorization: `Bearer ${wrongClaim}` },
      }),
      store,
      { now },
    ),
    await handlePairingRequest(
      makeRequest(`/api/v2/pairings/ZZZZZZZZ`, {
        method: "GET",
        headers: { Authorization: `Bearer ${tv.claimSecret}` },
      }),
      store,
      { now },
    ),
    await handlePairingRequest(
      makeRequest(`/api/v2/pairings/${code}`, {
        method: "DELETE",
        headers: { Authorization: `Bearer ${wrongClaim}` },
      }),
      store,
      { now },
    ),
  ];

  const bodies = [];
  for (const res of cases) {
    assert.equal(res.status, 404);
    assert.equal(res.headers.get("cache-control"), "no-store");
    bodies.push(await res.text());
  }
  assert.ok(bodies.every((body) => body === bodies[0]));
  // Record must still exist after failed DELETE
  assert.equal(store.size(), 1);

  // Expired code returns exact same 404 and deletes record
  nowMs += PAIRING_TTL_MS;
  const expiredPoll = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}`, {
      method: "GET",
      headers: { Authorization: `Bearer ${tv.claimSecret}` },
    }),
    store,
    { now },
  );
  assert.equal(expiredPoll.status, 404);
  assert.equal(await expiredPoll.text(), bodies[0]);
  assert.equal(store.size(), 0);
});

test("expired pairing returns 410 on /key and /payload and cleans up record", async () => {
  const store = createMemoryPairingStore();
  let nowMs = Date.parse("2026-12-08T12:00:00.000Z");
  const now = () => nowMs;
  const tv = await generateTvIdentity();
  const web = await generateTvIdentity();
  const code1 = "D2P5S6GH";
  const code2 = "E3Q6T7JK";

  for (const code of [code1, code2]) {
    await handlePairingRequest(
      makeRequest("/api/v2/pairings", {
        method: "POST",
        body: JSON.stringify({ code, publicKey: tv.publicKey, claimHash: tv.claimHash }),
      }),
      store,
      { now },
    );
  }

  nowMs += PAIRING_TTL_MS + 1000;

  const keyRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code1}/key`, { method: "GET" }),
    store,
    { now },
  );
  assert.equal(keyRes.status, 410);

  const payloadRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code2}/payload`, {
      method: "POST",
      body: JSON.stringify({
        ephemeralPublicKey: web.publicKey,
        iv: randomBytes(12).toString("base64url"),
        ciphertext: randomBytes(32).toString("base64url"),
      }),
    }),
    store,
    { now },
  );
  assert.equal(payloadRes.status, 410);
  assert.equal(store.size(), 0);
});

test("purgeExpiredPairings removes expired and malformed entries while preserving active entries", async () => {
  const store = createMemoryPairingStore();
  let nowMs = Date.parse("2026-12-08T12:00:00.000Z");
  const now = () => nowMs;
  const tv = await generateTvIdentity();

  await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code: "F4R7U8LM", publicKey: tv.publicKey, claimHash: tv.claimHash }),
    }),
    store,
    { now },
  );

  // 8 minutes later, open a second pairing
  nowMs += 8 * 60 * 1000;
  await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code: "G5S8V9NP", publicKey: tv.publicKey, claimHash: tv.claimHash }),
    }),
    store,
    { now },
  );

  // Inject a malformed record directly to ensure purge cleans corrupt blobs too
  await store.setIfNew("CORRUPT1", { broken: true });

  // 3 more minutes later (11 min total): first expired, second still active (3 min old)
  nowMs += 3 * 60 * 1000;
  const result = await purgeExpiredPairings(store, { now });
  assert.equal(result.scanned, 3);
  assert.equal(result.deleted, 2);
  assert.equal(store.size(), 1);
  assert.ok(await store.getWithEtag("G5S8V9NP"));
});

async function openAndSubmit(store, tv, code, now) {
  await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code, publicKey: tv.publicKey, claimHash: tv.claimHash }),
    }),
    store,
    { now },
  );
  const envelope = await cryptoLib.encryptPayload({ type: "M3U_URL" }, tv.publicKey, code);
  const submitted = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/payload`, { method: "POST", body: JSON.stringify(envelope) }),
    store,
    { now },
  );
  assert.equal(submitted.status, 200);
}

test("a ready payload can be fetched again after a dropped download, but not without limit", async () => {
  const store = createMemoryPairingStore();
  const now = () => Date.parse("2026-12-08T12:00:00.000Z");
  const tv = await generateTvIdentity();
  await openAndSubmit(store, tv, "F4R7U8LM", now);
  const poll = () =>
    handlePairingRequest(
      makeRequest("/api/v2/pairings/F4R7U8LM", {
        headers: { Authorization: `Bearer ${tv.claimSecret}` },
      }),
      store,
      { now },
    );

  for (let i = 0; i < MAX_READY_DOWNLOADS; i += 1) {
    assert.equal((await poll()).status, 200);
  }
  assert.equal((await poll()).status, 404);
  assert.equal(store.size(), 0);
});

test("acknowledging a payload removes the record and its download counter", async () => {
  const store = createMemoryPairingStore();
  const now = () => Date.parse("2026-12-08T12:00:00.000Z");
  const tv = await generateTvIdentity();
  await openAndSubmit(store, tv, "F4R7U8LM", now);
  const headers = { Authorization: `Bearer ${tv.claimSecret}` };
  await handlePairingRequest(makeRequest("/api/v2/pairings/F4R7U8LM", { headers }), store, { now });
  assert.equal(store.size(), 2);

  const ack = await handlePairingRequest(
    makeRequest("/api/v2/pairings/F4R7U8LM", { method: "DELETE", headers }),
    store,
    { now },
  );
  assert.equal(ack.status, 204);
  assert.equal(store.size(), 0);
});

test("purge skips an unreadable record and does not download the ones with a known expiry", async () => {
  const deleted = [];
  const downloaded = [];
  const store = {
    async *listKeys() {
      yield "BROKEN22";
      yield "EXPIRED2";
      yield "ACTIVE22";
      yield "LEGACY22";
    },
    async getExpiresAt(key) {
      if (key === "BROKEN22") throw new Error("storage unavailable");
      return { EXPIRED2: "2026-12-08T11:00:00.000Z", ACTIVE22: "2026-12-08T13:00:00.000Z" }[key] ?? null;
    },
    async getWithEtag(key) {
      downloaded.push(key);
      return { data: { expiresAt: "2026-12-08T11:00:00.000Z" }, etag: "1" };
    },
    async delete(key) {
      deleted.push(key);
    },
  };
  const result = await purgeExpiredPairings(store, {
    now: () => Date.parse("2026-12-08T12:00:00.000Z"),
  });
  assert.deepEqual(result, { scanned: 4, deleted: 2, failed: 1 });
  assert.deepEqual(deleted, ["EXPIRED2", "LEGACY22"]);
  assert.deepEqual(downloaded, ["LEGACY22"]);
});

test("validation rejects bad code patterns, invalid public keys, bad IVs, and oversized ciphertexts", async () => {
  const store = createMemoryPairingStore();
  const tv = await generateTvIdentity();
  const web = await generateTvIdentity();
  const code = "H6T9W2QR";

  // Invalid code patterns (contains O, I, 0, 1, lowercase, wrong length)
  for (const badCode of ["A7K9Q2B0", "A7K9Q2BO", "A7K9Q2BI", "A7K9Q2B1", "a7k9q2bc", "SHORT"]) {
    const res = await handlePairingRequest(
      makeRequest("/api/v2/pairings", {
        method: "POST",
        body: JSON.stringify({ code: badCode, publicKey: tv.publicKey, claimHash: tv.claimHash }),
      }),
      store,
    );
    assert.equal(res.status, 400);
  }

  // Invalid P-256 public key (65 bytes starting with 0x04, but all zeros -> off-curve)
  const offCurve = Buffer.concat([Buffer.from([0x04]), Buffer.alloc(64, 0)]).toString("base64url");
  const badKeyRes = await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code, publicKey: offCurve, claimHash: tv.claimHash }),
    }),
    store,
  );
  assert.equal(badKeyRes.status, 400);

  // Open valid pairing
  const openRes = await handlePairingRequest(
    makeRequest("/api/v2/pairings", {
      method: "POST",
      body: JSON.stringify({ code, publicKey: tv.publicKey, claimHash: tv.claimHash }),
    }),
    store,
  );
  assert.equal(openRes.status, 201);

  // Short IV
  const badIvRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/payload`, {
      method: "POST",
      body: JSON.stringify({
        ephemeralPublicKey: web.publicKey,
        iv: randomBytes(8).toString("base64url"),
        ciphertext: randomBytes(32).toString("base64url"),
      }),
    }),
    store,
  );
  assert.equal(badIvRes.status, 400);

  // Too-short ciphertext (< 17 bytes)
  const shortCtRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/payload`, {
      method: "POST",
      body: JSON.stringify({
        ephemeralPublicKey: web.publicKey,
        iv: randomBytes(12).toString("base64url"),
        ciphertext: randomBytes(16).toString("base64url"),
      }),
    }),
    store,
  );
  assert.equal(shortCtRes.status, 400);

  // Oversized ciphertext (> 4 MB)
  const oversized = Buffer.alloc(MAX_CIPHERTEXT_BYTES + 1, 0x41).toString("base64url");
  const largeRes = await handlePairingRequest(
    makeRequest(`/api/v2/pairings/${code}/payload`, {
      method: "POST",
      body: JSON.stringify({
        ephemeralPublicKey: web.publicKey,
        iv: randomBytes(12).toString("base64url"),
        ciphertext: oversized,
      }),
    }),
    store,
  );
  assert.equal(largeRes.status, 413);
});

test("committed cross-language vector verifies fingerprint, decrypts, and rejects tampering", async () => {
  const vector = JSON.parse(readFileSync(VECTOR_PATH, "utf8"));

  // Fingerprint matches raw TV public key
  const computedFingerprint = await cryptoLib.computePublicKeyFingerprint(vector.tvPublicKey);
  assert.equal(computedFingerprint, vector.tvFingerprint);
  assert.equal(computedFingerprint.length, 6);

  // Import TV private key via PKCS#8 and JWK, verify both decrypt to exact expected payload
  const pkcs8Bytes = cryptoLib.base64UrlToBytes(vector.tvPrivateKeyPkcs8);
  const tvPrivateFromPkcs8 = await globalThis.crypto.subtle.importKey(
    "pkcs8",
    pkcs8Bytes,
    { name: "ECDH", namedCurve: "P-256" },
    false,
    ["deriveBits"],
  );
  const tvPrivateFromJwk = await globalThis.crypto.subtle.importKey(
    "jwk",
    vector.tvPrivateKeyJwk,
    { name: "ECDH", namedCurve: "P-256" },
    false,
    ["deriveBits"],
  );

  const decryptedFromPkcs8 = await cryptoLib.decryptEnvelope(
    vector.envelope,
    tvPrivateFromPkcs8,
    vector.pairingCode,
  );
  assert.deepEqual(decryptedFromPkcs8, vector.expectedPayload);

  const decryptedFromJwk = await cryptoLib.decryptEnvelope(
    vector.envelope,
    tvPrivateFromJwk,
    vector.pairingCode,
  );
  assert.deepEqual(decryptedFromJwk, vector.expectedPayload);

  // Tampering with pairing code (salt + AAD) must fail
  await assert.rejects(
    cryptoLib.decryptEnvelope(vector.envelope, tvPrivateFromPkcs8, "B7K9Q2BC"),
  );

  // Tampering with ciphertext must fail
  const tamperedCt = cryptoLib.base64UrlToBytes(vector.envelope.ciphertext);
  tamperedCt[0] ^= 0xff;
  await assert.rejects(
    cryptoLib.decryptEnvelope(
      { ...vector.envelope, ciphertext: cryptoLib.bytesToBase64Url(tamperedCt) },
      tvPrivateFromPkcs8,
      vector.pairingCode,
    ),
  );
});
