# Connected IdealPlayer v2 (Netlify)

Connected IdealPlayer lets an Android TV user add a playlist (Xtream / Portal, M3U URL, or local
M3U file) from a phone browser without typing long URLs or credentials with the TV remote.

Protocol v2 replaces the disabled v1 Supabase flow with an **end-to-end encrypted (E2EE)**,
owner-authenticated relay hosted on **Netlify** at `https://idealplayer.netlify.app`.

---

## Architecture

- **Static companion site (`web/remote-setup/`)**: published at `https://idealplayer.netlify.app`
  with strict CSP (`connect-src 'self'`) and security headers in `netlify.toml` (preserving
  `web/remote-setup/_headers` for `/review/demo.m3u` and `/review/licenses/*`).
- **Pairing API (`netlify/functions/open-pairing.mjs`, `netlify/functions/pairings.mjs`)**: Netlify
  Functions v2 endpoints serving `/api/v2/pairings` and `/api/v2/pairings/*`, backed by the
  `@netlify/blobs` store `connected-pairings` with `consistency: "strong"`. They are separate only so
  that opening a code can have a stricter rate limit.
- **Protocol core (`netlify/lib/pairing-core.mjs`)**: store-agnostic pure ESM module behind a small
  store interface (`getWithEtag`, `getExpiresAt`, `setIfNew`, `setIfMatch`, `delete`, `listKeys`), unit-tested with
  an in-memory store.
- **Scheduled purge (`netlify/functions/purge-pairings.mjs`)**: runs every 15 minutes
  (`*/15 * * * *`) to delete any expired or malformed records left behind if a TV disconnects before
  sending `DELETE`. Expiry is read from blob metadata, so envelopes are not downloaded, and one
  unreadable record does not stop the sweep.
- **Android TV client (`core/connected/`, `data/repository/ConnectedSetupRepository.kt`,
  `ui/onboarding/`)**: keeps the ephemeral P-256 private key and 32-byte `claimSecret` strictly in
  memory, displays the QR code + 8-char code + 6-char security fingerprint, requires an explicit
  on-TV confirmation dialog showing only name/type/host before saving, and sends an authenticated
  `DELETE` ACK on both add and cancel.

### Cryptographic Suite (Android JCA + WebCrypto)

| Primitive | Specification |
| --- | --- |
| Key agreement | ECDH P-256 (`secp256r1`), uncompressed X9.62 public points (65 bytes: `0x04 \|\| X(32) \|\| Y(32)`), base64url without padding |
| Key derivation | HKDF-SHA256 (`salt = UTF-8(pairingCode)`, `info = "idealplayer-connected-v2"`, output = 32 bytes) |
| Compression | GZIP before encryption (`CompressionStream("gzip")` on web, bounded `GZIPInputStream` on Android) |
| Authenticated encryption | AES-256-GCM (12-byte random IV, 128-bit tag, `AAD = UTF-8("idealplayer-connected-v2|" + pairingCode)`) |
| Key fingerprint | First 6 characters of base32 (pairing alphabet `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`) of `SHA-256(tvPublicKeyRaw65)` |
| Owner claim | 32-byte random `claimSecret` (`Authorization: Bearer <base64url(claimSecret)>`); server stores only `claimHash = base64url(SHA-256(claimSecretBytes))` and compares with `crypto.timingSafeEqual` |

### Endpoints

All endpoints return `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, and no CORS
headers (companion web is same-origin; Android makes direct HTTPS calls).

| Method & Path | Auth | Success | Error codes |
| --- | --- | --- | --- |
| `POST /api/v2/pairings` | None (creates session with `{ code, publicKey, claimHash }`) | `201` `{ status: "pending", expiresAt }` | `400` invalid input, `409` active code collision, `413` body too large |
| `GET /api/v2/pairings/:code/key` | None (pending & unexpired only) | `200` `{ publicKey }` | `400` bad code, `404` unknown, `409` already submitted, `410` expired |
| `POST /api/v2/pairings/:code/payload` | None (pending & unexpired, submit-once via ETag) | `200` `{ status: "ready" }` | `400` bad envelope, `404` unknown, `409` already used, `410` expired, `413` > 4 MB ciphertext |
| `GET /api/v2/pairings/:code` | `Authorization: Bearer <claimSecret>` | `200` `{ status: "pending" }` or `{ status: "ready", envelope }` | `400` malformed code, `404` uniform for missing/wrong claim, unknown, or expired |
| `DELETE /api/v2/pairings/:code` | `Authorization: Bearer <claimSecret>` | `204 No Content` | `400` malformed code, `404` uniform for missing/wrong claim, unknown, or expired |

---

## Threat Model

1. **Server / relay compromise or passive observation**:
   - Payloads are gzipped and encrypted with AES-256-GCM to an ephemeral ECDH P-256 key pair held
     only in TV memory. The server stores only ciphertext and cannot read playlist URLs, Xtream
     credentials, or M3U files.
   - QR URLs carry the TV public key in the URL fragment (`https://idealplayer.netlify.app/?code=<CODE>#k=<tvPublicKey>`), which browsers never transmit to servers.
   - On QR scan, the companion page fetches `GET /api/v2/pairings/:code/key` and refuses to submit
     if the server key differs from `#k=` (defending against server key substitution).
   - On manual code entry (no `#k=`), the page computes the 6-character fingerprint of the server
     key and requires the user to confirm it matches the TV screen before submitting.
2. **Unauthorized payload read (v1 flaw)**:
   - Polling and deleting require the 32-byte `claimSecret` generated by the TV. The server stores
     only `SHA-256(claimSecret)` and compares in constant time. Missing claim, wrong claim, unknown
     code, and expired code all return an identical `404 {"error":"not_found"}`.
3. **Code guessing / racing the real user**:
   - The 8-character pairing code (~40 bits) is protected by per-IP rate limiting and a 10-minute
     TTL. Even if an attacker guesses an active code and submits a payload first, submit-once
     (`onlyIfMatch` ETag) blocks overwrites and the TV displays an explicit confirmation dialog
     (playlist name, type, and host only — never full URL or credentials) with Back = Cancel so
     an unexpected playlist is rejected and deleted.
4. **Data retention & logging**:
   - Functions and web client never log bodies, pairing codes, claims, keys, or envelopes. The host
     itself may keep short-lived technical request logs (IP address, time, request path), and the
     path contains the pairing code; `PRIVACY.md` says so.
   - Records are deleted immediately on TV `DELETE` ACK, rejected on every read past `expiresAt`
     (10 minutes), and swept every 15 minutes by `purge-pairings`.
5. **Size & resource abuse**:
   - Plaintext playlists are capped at 5 MB (`CONNECTED_SETUP_MAX_PLAYLIST_BYTES`).
   - Compressed ciphertext is capped at 4 MB (`MAX_CIPHERTEXT_BYTES`), keeping the base64url JSON
     envelope (~5.33 MB) under Netlify's 6 MB synchronous function payload limit.
   - A ready envelope can be downloaded at most 10 times (`MAX_READY_DOWNLOADS`); the pairing is then
     deleted and the TV sees an expired code.
   - Android enforces an 8 MB bounded gunzip ceiling to prevent decompression bombs.

### Netlify Free Plan Considerations

- **Code-based rate limiting**: Available on the Free plan, capped at **2 rules per project**.
  Both are in use: `open-pairing.mjs` allows 20 new codes and `pairings.mjs` 120 other requests per
  minute and address (`aggregateBy: ["ip", "domain"]`, `action: "rate_limit"`).
- **Function payload limit**: 6 MB buffered request/response limit on synchronous functions; the
  4 MB raw ciphertext limit keeps base64url-encoded JSON bodies safely below 6 MB.
- **Scheduled functions**: Available on the Free plan (30 s execution timeout). Running every
  15 minutes (`*/15 * * * *`) executes ~2,976 short invocations per month against the Free tier
  monthly credit pool.

---

## Local Development

Prerequisites: Node.js 20+.

```bash
npm ci
npm test
npx netlify dev
```

`netlify dev` serves `web/remote-setup/` and mounts the v2 functions at `/api/v2/pairings*` with a
local emulated `@netlify/blobs` store on `http://localhost:8888`.

---

## Human Deployment Steps

Deployment is performed manually by a human operator (never automated by an agent):

1. Ensure dependencies and tests pass locally:
   ```bash
   npm ci
   npm test
   ```
2. Log in and link the repo root to the existing `idealplayer` Netlify site:
   ```bash
   npx netlify login
   npx netlify link --name idealplayer
   ```
   Confirm in the Netlify dashboard that Netlify Blobs and Scheduled Functions are enabled for the
   site, and that the site has no conflicting custom publish directory overriding `netlify.toml`.
3. Deploy to production:
   ```bash
   npx netlify deploy --prod
   ```
4. Run the post-deploy smoke tests below against `https://idealplayer.netlify.app`.
5. Verify a debug TV build end-to-end (QR scan, manual entry with fingerprint confirmation, add,
   cancel, and expiry).
6. Only after production verification succeeds, build the Play release APK/AAB with:
   ```bash
   ./gradlew :app:assembleRelease :app:bundleRelease -PconnectedSetupV2Verified=true
   ```
   Without `-PconnectedSetupV2Verified=true`, release builds keep `BuildConfig.REMOTE_SETUP_ENABLED = false`.

---

## Post-Deploy Smoke Tests

### 1. Security headers and static review assets

```bash
curl -sSI https://idealplayer.netlify.app/ | grep -iE 'content-security-policy|strict-transport-security|x-frame-options|referrer-policy'
curl -sSI https://idealplayer.netlify.app/review/demo.m3u | grep -iE 'content-type|cache-control|access-control-allow-origin'
curl -sSI https://idealplayer.netlify.app/privacy | head -n 5
```

### 2. Full API v2 lifecycle (synthetic test data)

Run with Node 20+ (creates synthetic key/claim, opens pairing, checks `/key`, checks unauthenticated
404, submits synthetic envelope, confirms duplicate 409, polls with bearer, deletes with bearer, and
confirms post-delete 404):

```bash
node -e '
const crypto = require("node:crypto");
const base = "https://idealplayer.netlify.app";
(async () => {
  const kp = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, false, ["deriveBits"]);
  const pub = Buffer.from(await crypto.subtle.exportKey("raw", kp.publicKey)).toString("base64url");
  const claimBytes = crypto.randomBytes(32);
  const claim = claimBytes.toString("base64url");
  const claimHash = crypto.createHash("sha256").update(claimBytes).digest("base64url");
  const code = "SMK2T3V4";

  const open = await fetch(`${base}/api/v2/pairings`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ code, publicKey: pub, claimHash }),
  });
  console.log("POST /pairings:", open.status, await open.text());

  const keyRes = await fetch(`${base}/api/v2/pairings/${code}/key`);
  console.log("GET /key:", keyRes.status, await keyRes.text());

  const unauthPoll = await fetch(`${base}/api/v2/pairings/${code}`);
  console.log("GET unauth (expect 404):", unauthPoll.status);

  const authPoll1 = await fetch(`${base}/api/v2/pairings/${code}`, {
    headers: { Authorization: `Bearer ${claim}` },
  });
  console.log("GET auth pending:", authPoll1.status, await authPoll1.text());

  const env = {
    ephemeralPublicKey: pub,
    iv: crypto.randomBytes(12).toString("base64url"),
    ciphertext: crypto.randomBytes(32).toString("base64url"),
  };
  const submit1 = await fetch(`${base}/api/v2/pairings/${code}/payload`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(env),
  });
  console.log("POST /payload (expect 200):", submit1.status, await submit1.text());

  const submit2 = await fetch(`${base}/api/v2/pairings/${code}/payload`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(env),
  });
  console.log("POST /payload duplicate (expect 409):", submit2.status);

  const authPoll2 = await fetch(`${base}/api/v2/pairings/${code}`, {
    headers: { Authorization: `Bearer ${claim}` },
  });
  console.log("GET auth ready:", authPoll2.status, (await authPoll2.json()).status);

  const del = await fetch(`${base}/api/v2/pairings/${code}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${claim}` },
  });
  console.log("DELETE ACK (expect 204):", del.status);

  const afterDel = await fetch(`${base}/api/v2/pairings/${code}`, {
    headers: { Authorization: `Bearer ${claim}` },
  });
  console.log("GET after DELETE (expect 404):", afterDel.status);
})();
'
```
