// Connected IdealPlayer v2 pairing protocol core (pure store-agnostic module).
// Never log request bodies, pairing codes, claims, keys, or encrypted envelopes.

import { createHash, timingSafeEqual, webcrypto } from "node:crypto";

export const PAIRING_CODE_LENGTH = 8;
export const PAIRING_CODE_PATTERN = /^[A-HJ-NP-Z2-9]{8}$/;
export const PAIRING_TTL_MS = 10 * 60 * 1000;

export const PUBLIC_KEY_RAW_BYTES = 65;
export const PUBLIC_KEY_BASE64URL_LENGTH = 87;
export const CLAIM_SECRET_BYTES = 32;
export const CLAIM_HASH_BYTES = 32;
export const CLAIM_BASE64URL_LENGTH = 43;
export const IV_BYTES = 12;
export const IV_BASE64URL_LENGTH = 16;

// Plaintext playlists are capped at 5 MB; compressed ciphertext is capped at 4 MB
// so the base64url-encoded JSON envelope stays safely below Netlify's 6 MB body limit.
export const MAX_CIPHERTEXT_BYTES = 4 * 1024 * 1024;
export const MIN_CIPHERTEXT_BYTES = 17; // >= 1 byte ciphertext + 16-byte GCM tag
export const MAX_CIPHERTEXT_BASE64URL_LENGTH = Math.ceil((MAX_CIPHERTEXT_BYTES * 4) / 3);
export const MAX_OPEN_REQUEST_BYTES = 4 * 1024;
export const MAX_PAYLOAD_REQUEST_BYTES = MAX_CIPHERTEXT_BASE64URL_LENGTH + 64 * 1024;

// The TV needs one download; the rest covers dropped connections and app restarts. Past the cap
// the pairing is closed so one code cannot be used to pull the 4 MB record over and over.
export const MAX_READY_DOWNLOADS = 10;
const DOWNLOAD_COUNTER_SUFFIX = ".downloads";

const BASE64URL_PATTERN = /^[A-Za-z0-9_-]+$/;
const BEARER_PATTERN = /^Bearer ([A-Za-z0-9_-]{43})$/;
const subtle = globalThis.crypto?.subtle ?? webcrypto.subtle;

const BASE_HEADERS = Object.freeze({
  "Cache-Control": "no-store",
  "X-Content-Type-Options": "nosniff",
});

export function createMemoryPairingStore() {
  const entries = new Map();
  let versionCounter = 0;

  return {
    async getWithEtag(key) {
      const entry = entries.get(key);
      if (!entry) return null;
      return { data: structuredClone(entry.data), etag: entry.etag };
    },
    async getExpiresAt(key) {
      return entries.get(key)?.data?.expiresAt ?? null;
    },
    async setIfNew(key, value) {
      if (entries.has(key)) return { modified: false };
      const etag = `mem-${++versionCounter}`;
      entries.set(key, { data: structuredClone(value), etag });
      return { modified: true, etag };
    },
    async setIfMatch(key, value, etag) {
      const current = entries.get(key);
      if (!current || current.etag !== etag) return { modified: false };
      const nextEtag = `mem-${++versionCounter}`;
      entries.set(key, { data: structuredClone(value), etag: nextEtag });
      return { modified: true, etag: nextEtag };
    },
    async delete(key) {
      entries.delete(key);
    },
    async *listKeys() {
      for (const key of [...entries.keys()]) {
        yield key;
      }
    },
    size() {
      return entries.size;
    },
  };
}

export function decodeBase64UrlStrict(value) {
  if (typeof value !== "string" || value.length === 0) return null;
  if (value.length % 4 === 1 || !BASE64URL_PATTERN.test(value)) return null;
  const decoded = Buffer.from(value, "base64url");
  if (decoded.toString("base64url") !== value) return null;
  return decoded;
}

export async function isValidP256PublicKey(encoded) {
  if (typeof encoded !== "string" || encoded.length !== PUBLIC_KEY_BASE64URL_LENGTH) {
    return false;
  }
  const raw = decodeBase64UrlStrict(encoded);
  if (!raw || raw.length !== PUBLIC_KEY_RAW_BYTES || raw[0] !== 0x04) {
    return false;
  }
  try {
    await subtle.importKey(
      "raw",
      raw,
      { name: "ECDH", namedCurve: "P-256" },
      false,
      [],
    );
    return true;
  } catch {
    return false;
  }
}

export function isValidClaimHash(encoded) {
  if (typeof encoded !== "string" || encoded.length !== CLAIM_BASE64URL_LENGTH) {
    return false;
  }
  const raw = decodeBase64UrlStrict(encoded);
  return raw !== null && raw.length === CLAIM_HASH_BYTES;
}

export function isValidIv(encoded) {
  if (typeof encoded !== "string" || encoded.length !== IV_BASE64URL_LENGTH) {
    return false;
  }
  const raw = decodeBase64UrlStrict(encoded);
  return raw !== null && raw.length === IV_BYTES;
}

export function verifyBearerClaim(request, expectedClaimHash) {
  const authHeader = request.headers.get("authorization") ?? "";
  const match = BEARER_PATTERN.exec(authHeader);
  if (!match) return false;

  const secretBytes = decodeBase64UrlStrict(match[1]);
  const expectedBytes = decodeBase64UrlStrict(expectedClaimHash);
  if (
    !secretBytes ||
    secretBytes.length !== CLAIM_SECRET_BYTES ||
    !expectedBytes ||
    expectedBytes.length !== CLAIM_HASH_BYTES
  ) {
    return false;
  }

  const actualHash = createHash("sha256").update(secretBytes).digest();
  return timingSafeEqual(actualHash, expectedBytes);
}

export function isRecordExpired(record, nowMs = Date.now()) {
  if (!record || typeof record !== "object") return true;
  const expiresAtMs =
    typeof record.expiresAt === "number"
      ? record.expiresAt
      : Date.parse(String(record.expiresAt ?? ""));
  return !Number.isFinite(expiresAtMs) || nowMs >= expiresAtMs;
}

export async function handlePairingRequest(request, store, options = {}) {
  const now = options.now ?? (() => Date.now());
  const url = new URL(request.url);
  const pathname = url.pathname.replace(/\/+$/, "") || "/";

  if (pathname === "/api/v2/pairings") {
    if (request.method !== "POST") {
      return methodNotAllowed("POST");
    }
    return handleOpenPairing(request, store, now);
  }

  const prefix = "/api/v2/pairings/";
  if (!pathname.startsWith(prefix)) {
    return jsonResponse({ error: "not_found" }, 404);
  }

  const remainder = pathname.slice(prefix.length);
  const parts = remainder.split("/");
  const code = parts[0] ?? "";

  if (parts.length === 1) {
    if (!PAIRING_CODE_PATTERN.test(code)) {
      return jsonResponse({ error: "invalid_pairing_code" }, 400);
    }
    if (request.method === "GET") {
      return handlePollPairing(request, store, code, now);
    }
    if (request.method === "DELETE") {
      return handleDeletePairing(request, store, code, now);
    }
    return methodNotAllowed("GET, DELETE");
  }

  if (parts.length === 2 && parts[1] === "key") {
    if (!PAIRING_CODE_PATTERN.test(code)) {
      return jsonResponse({ error: "invalid_pairing_code" }, 400);
    }
    if (request.method !== "GET") {
      return methodNotAllowed("GET");
    }
    return handleGetPairingKey(store, code, now);
  }

  if (parts.length === 2 && parts[1] === "payload") {
    if (!PAIRING_CODE_PATTERN.test(code)) {
      return jsonResponse({ error: "invalid_pairing_code" }, 400);
    }
    if (request.method !== "POST") {
      return methodNotAllowed("POST");
    }
    return handleSubmitPayload(request, store, code, now);
  }

  return jsonResponse({ error: "not_found" }, 404);
}

export async function purgeExpiredPairings(store, options = {}) {
  const now = options.now ?? (() => Date.now());
  const nowMs = now();
  let scanned = 0;
  let deleted = 0;
  let failed = 0;

  const keys = store.listKeys();
  for await (const key of keys) {
    scanned += 1;
    // One unreadable record must not keep the ones after it on the server.
    try {
      if (await isStoredRecordExpired(store, key, nowMs)) {
        await store.delete(key);
        deleted += 1;
      }
    } catch {
      failed += 1;
    }
  }

  return { scanned, deleted, failed };
}

async function isStoredRecordExpired(store, key, nowMs) {
  // Metadata answers without downloading an envelope of up to 4 MB.
  const expiresAt = await store.getExpiresAt(key);
  if (expiresAt) return isRecordExpired({ expiresAt }, nowMs);
  const entry = await store.getWithEtag(key);
  return !entry || isRecordExpired(entry.data, nowMs);
}

async function deletePairing(store, code) {
  await store.delete(code);
  await store.delete(code + DOWNLOAD_COUNTER_SUFFIX);
}

/** Counts one envelope download; false once this pairing has used up its allowance. */
async function claimDownload(store, code, expiresAt) {
  const key = code + DOWNLOAD_COUNTER_SUFFIX;
  for (let attempt = 0; attempt < 3; attempt += 1) {
    const current = await store.getWithEtag(key);
    if (!current) {
      if ((await store.setIfNew(key, { count: 1, expiresAt })).modified) return true;
      continue;
    }
    const count = Number(current.data?.count);
    if (!Number.isInteger(count) || count >= MAX_READY_DOWNLOADS) return false;
    const updated = await store.setIfMatch(key, { count: count + 1, expiresAt }, current.etag);
    if (updated.modified) return true;
  }
  // Only parallel downloads of the same record lose three races in a row.
  return null;
}

async function handleOpenPairing(request, store, now) {
  const parsed = await readJsonBody(request, MAX_OPEN_REQUEST_BYTES);
  if (!parsed.ok) return parsed.response;

  const { code, publicKey, claimHash } = parsed.body;
  if (typeof code !== "string" || !PAIRING_CODE_PATTERN.test(code)) {
    return jsonResponse({ error: "invalid_pairing_code" }, 400);
  }
  if (!(await isValidP256PublicKey(publicKey))) {
    return jsonResponse({ error: "invalid_public_key" }, 400);
  }
  if (!isValidClaimHash(claimHash)) {
    return jsonResponse({ error: "invalid_claim_hash" }, 400);
  }

  const createdAtMs = now();
  const expiresAtMs = createdAtMs + PAIRING_TTL_MS;
  const record = {
    status: "pending",
    publicKey,
    claimHash,
    createdAt: new Date(createdAtMs).toISOString(),
    expiresAt: new Date(expiresAtMs).toISOString(),
  };

  let created = await store.setIfNew(code, record);
  if (!created.modified) {
    const existing = await store.getWithEtag(code);
    if (existing && isRecordExpired(existing.data, createdAtMs)) {
      await deletePairing(store, code);
      created = await store.setIfNew(code, record);
    }
    if (!created.modified) {
      return jsonResponse({ error: "pairing_already_exists" }, 409);
    }
  }

  return jsonResponse(
    { status: "pending", expiresAt: record.expiresAt },
    201,
  );
}

async function handleGetPairingKey(store, code, now) {
  const existing = await store.getWithEtag(code);
  if (!existing) {
    return jsonResponse({ error: "not_found" }, 404);
  }
  if (isRecordExpired(existing.data, now())) {
    await deletePairing(store, code);
    return jsonResponse({ error: "pairing_expired" }, 410);
  }
  if (existing.data.status !== "pending") {
    return jsonResponse({ error: "pairing_already_used" }, 409);
  }
  return jsonResponse({ publicKey: existing.data.publicKey }, 200);
}

async function handleSubmitPayload(request, store, code, now) {
  const parsed = await readJsonBody(request, MAX_PAYLOAD_REQUEST_BYTES);
  if (!parsed.ok) return parsed.response;

  const { ephemeralPublicKey, iv, ciphertext } = parsed.body;
  if (!(await isValidP256PublicKey(ephemeralPublicKey))) {
    return jsonResponse({ error: "invalid_ephemeral_public_key" }, 400);
  }
  if (!isValidIv(iv)) {
    return jsonResponse({ error: "invalid_iv" }, 400);
  }
  if (typeof ciphertext !== "string" || ciphertext.length === 0) {
    return jsonResponse({ error: "invalid_ciphertext" }, 400);
  }
  if (ciphertext.length > MAX_CIPHERTEXT_BASE64URL_LENGTH) {
    return jsonResponse({ error: "payload_too_large" }, 413);
  }
  const ciphertextBytes = decodeBase64UrlStrict(ciphertext);
  if (!ciphertextBytes || ciphertextBytes.length < MIN_CIPHERTEXT_BYTES) {
    return jsonResponse({ error: "invalid_ciphertext" }, 400);
  }
  if (ciphertextBytes.length > MAX_CIPHERTEXT_BYTES) {
    return jsonResponse({ error: "payload_too_large" }, 413);
  }

  const existing = await store.getWithEtag(code);
  if (!existing) {
    return jsonResponse({ error: "not_found" }, 404);
  }
  const nowMs = now();
  if (isRecordExpired(existing.data, nowMs)) {
    await deletePairing(store, code);
    return jsonResponse({ error: "pairing_expired" }, 410);
  }
  if (existing.data.status !== "pending") {
    return jsonResponse({ error: "pairing_already_used" }, 409);
  }

  const nextRecord = {
    ...existing.data,
    status: "ready",
    envelope: {
      ephemeralPublicKey,
      iv,
      ciphertext,
    },
  };
  const updated = await store.setIfMatch(code, nextRecord, existing.etag);
  if (!updated.modified) {
    const after = await store.getWithEtag(code);
    if (!after) {
      return jsonResponse({ error: "not_found" }, 404);
    }
    if (isRecordExpired(after.data, now())) {
      await deletePairing(store, code);
      return jsonResponse({ error: "pairing_expired" }, 410);
    }
    return jsonResponse({ error: "pairing_already_used" }, 409);
  }

  return jsonResponse({ status: "ready" }, 200);
}

async function handlePollPairing(request, store, code, now) {
  const existing = await store.getWithEtag(code);
  if (!existing) {
    return jsonResponse({ error: "not_found" }, 404);
  }
  if (isRecordExpired(existing.data, now())) {
    await deletePairing(store, code);
    return jsonResponse({ error: "not_found" }, 404);
  }
  if (!verifyBearerClaim(request, existing.data.claimHash)) {
    return jsonResponse({ error: "not_found" }, 404);
  }

  if (existing.data.status === "ready" && existing.data.envelope) {
    const allowed = await claimDownload(store, code, existing.data.expiresAt);
    if (allowed === null) {
      return jsonResponse({ error: "rate_limited" }, 429);
    }
    if (!allowed) {
      await deletePairing(store, code);
      return jsonResponse({ error: "not_found" }, 404);
    }
    return jsonResponse(
      { status: "ready", envelope: existing.data.envelope },
      200,
    );
  }
  return jsonResponse({ status: "pending" }, 200);
}

async function handleDeletePairing(request, store, code, now) {
  const existing = await store.getWithEtag(code);
  if (!existing) {
    return jsonResponse({ error: "not_found" }, 404);
  }
  if (isRecordExpired(existing.data, now())) {
    await deletePairing(store, code);
    return jsonResponse({ error: "not_found" }, 404);
  }
  if (!verifyBearerClaim(request, existing.data.claimHash)) {
    return jsonResponse({ error: "not_found" }, 404);
  }

  await deletePairing(store, code);
  return new Response(null, { status: 204, headers: BASE_HEADERS });
}

async function readJsonBody(request, maxBytes) {
  const contentLengthHeader = request.headers.get("content-length");
  if (contentLengthHeader !== null) {
    const declaredLength = Number(contentLengthHeader);
    if (Number.isFinite(declaredLength) && declaredLength > maxBytes) {
      return { ok: false, response: jsonResponse({ error: "payload_too_large" }, 413) };
    }
  }

  let rawBuffer;
  try {
    rawBuffer = await readBoundedBytes(request, maxBytes);
  } catch (error) {
    if (error && error.name === "PayloadTooLargeError") {
      return { ok: false, response: jsonResponse({ error: "payload_too_large" }, 413) };
    }
    return { ok: false, response: jsonResponse({ error: "invalid_json" }, 400) };
  }

  try {
    const text = new TextDecoder("utf-8", { fatal: true }).decode(rawBuffer);
    const parsed = JSON.parse(text);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      return { ok: false, response: jsonResponse({ error: "invalid_json" }, 400) };
    }
    return { ok: true, body: parsed };
  } catch {
    return { ok: false, response: jsonResponse({ error: "invalid_json" }, 400) };
  }
}

async function readBoundedBytes(request, maxBytes) {
  if (!request.body || typeof request.body.getReader !== "function") {
    const buffer = new Uint8Array(await request.arrayBuffer());
    if (buffer.byteLength > maxBytes) {
      const error = new Error("payload_too_large");
      error.name = "PayloadTooLargeError";
      throw error;
    }
    return buffer;
  }

  const reader = request.body.getReader();
  const chunks = [];
  let total = 0;

  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (!value) continue;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel().catch(() => {});
        const error = new Error("payload_too_large");
        error.name = "PayloadTooLargeError";
        throw error;
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }

  const combined = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    combined.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return combined;
}

function jsonResponse(body, status, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...BASE_HEADERS,
      "Content-Type": "application/json; charset=utf-8",
      ...extraHeaders,
    },
  });
}

function methodNotAllowed(allowHeader) {
  return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: allowHeader });
}
