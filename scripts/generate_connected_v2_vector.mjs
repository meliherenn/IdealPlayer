#!/usr/bin/env node
// Generates a deterministic synthetic cross-language test vector for Connected IdealPlayer v2.
// Output: app/src/test/resources/connected_setup_v2_vector.json
// All keys, codes, URLs, and credentials in this file are strictly synthetic test fixtures.

import { createPrivateKey, createPublicKey, hkdfSync, diffieHellman } from "node:crypto";
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const cryptoLib = require("../web/remote-setup/crypto.js");

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, "..");
const outputPath = resolve(repoRoot, "app/src/test/resources/connected_setup_v2_vector.json");

// Derive exact public point from synthetic private scalar d using Node's EC key derivation
// so both JWK and PKCS8 are guaranteed mathematically consistent on P-256.
function deriveConsistentP256KeyPair(privateScalarHex) {
  const dBytes = Buffer.from(privateScalarHex, "hex");
  // Build SEC1 ECPrivateKey DER for P-256 (RFC 5915):
  // SEQUENCE { INTEGER 1, OCTET STRING (32-byte d), [0] OID prime256v1 (1.2.840.10045.3.1.7) }
  const sec1Der = Buffer.concat([
    Buffer.from("30310201010420", "hex"),
    dBytes,
    Buffer.from("a00a06082a8648ce3d030107", "hex"),
  ]);
  const privateKeyObj = createPrivateKey({ key: sec1Der, format: "der", type: "sec1" });
  const publicKeyObj = createPublicKey(privateKeyObj);
  const privateJwk = privateKeyObj.export({ format: "jwk" });
  const publicJwk = publicKeyObj.export({ format: "jwk" });
  const pkcs8Der = privateKeyObj.export({ format: "der", type: "pkcs8" });

  const xBytes = Buffer.from(publicJwk.x, "base64url");
  const yBytes = Buffer.from(publicJwk.y, "base64url");
  const rawPublic = Buffer.concat([Buffer.from([0x04]), xBytes, yBytes]);

  return {
    privateKeyObj,
    publicKeyObj,
    privateJwk,
    publicJwk,
    pkcs8Der,
    rawPublic,
    publicKeyBase64Url: rawPublic.toString("base64url"),
  };
}

async function main() {
  const pairingCode = "A7K9Q2BC";
  // Fixed 32-byte synthetic private scalars (1 < d < n for P-256)
  const tv = deriveConsistentP256KeyPair(
    "0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f20",
  );
  const web = deriveConsistentP256KeyPair(
    "201f1e1d1c1b1a191817161514131211100f0e0d0c0b0a090807060504030201",
  );

  // Fixed 12-byte synthetic IV
  const iv = Buffer.from("00112233445566778899aabb", "hex");

  const payload = {
    version: 2,
    source: "connected-idealplayer",
    pairingCode,
    playlist: {
      name: "Salon Synthetic List",
      type: "xtream",
      epgUrl: "https://epg.example.test/guide.xml",
      rememberOnStart: true,
      epgAutoSync: false,
      serverUrl: "https://portal.example.test:8443",
      username: "synthetic_user",
      password: "synthetic-pass-01",
    },
  };

  // Import into WebCrypto using the same code path as the companion web app.
  const webPrivateCryptoKey = await globalThis.crypto.subtle.importKey(
    "pkcs8",
    web.pkcs8Der,
    { name: "ECDH", namedCurve: "P-256" },
    false,
    ["deriveBits"],
  );
  const webPublicCryptoKey = await globalThis.crypto.subtle.importKey(
    "raw",
    web.rawPublic,
    { name: "ECDH", namedCurve: "P-256" },
    true,
    [],
  );

  const envelope = await cryptoLib.encryptPayload(payload, tv.publicKeyBase64Url, pairingCode, {
    ephemeralKeyPair: {
      privateKey: webPrivateCryptoKey,
      publicKey: webPublicCryptoKey,
    },
    iv,
  });

  const tvFingerprint = await cryptoLib.computePublicKeyFingerprint(tv.rawPublic);

  // Independent Node crypto cross-check for intermediate values
  const sharedSecret = diffieHellman({
    privateKey: tv.privateKeyObj,
    publicKey: web.publicKeyObj,
  });
  const aesKey = Buffer.from(
    hkdfSync(
      "sha256",
      sharedSecret,
      Buffer.from(pairingCode, "utf8"),
      Buffer.from(cryptoLib.HKDF_INFO, "utf8"),
      32,
    ),
  );

  // Self-verify round-trip decryption through WebCrypto before writing
  const tvPrivateCryptoKey = await globalThis.crypto.subtle.importKey(
    "pkcs8",
    tv.pkcs8Der,
    { name: "ECDH", namedCurve: "P-256" },
    false,
    ["deriveBits"],
  );
  const decrypted = await cryptoLib.decryptEnvelope(envelope, tvPrivateCryptoKey, pairingCode);
  if (JSON.stringify(decrypted) !== JSON.stringify(payload)) {
    throw new Error("Round-trip self-verification failed!");
  }

  const vector = {
    description:
      "Synthetic Connected IdealPlayer v2 cross-language crypto vector (ECDH P-256 + HKDF-SHA256 + gzip + AES-256-GCM)",
    pairingCode,
    hkdfInfo: cryptoLib.HKDF_INFO,
    aad: `${cryptoLib.AAD_PREFIX}${pairingCode}`,
    tvPrivateKeyPkcs8: tv.pkcs8Der.toString("base64url"),
    tvPrivateKeyJwk: tv.privateJwk,
    tvPublicKey: tv.publicKeyBase64Url,
    tvFingerprint,
    webEphemeralPrivateKeyPkcs8: web.pkcs8Der.toString("base64url"),
    webEphemeralPrivateKeyJwk: web.privateJwk,
    webEphemeralPublicKey: web.publicKeyBase64Url,
    sharedSecretHex: sharedSecret.toString("hex"),
    aesKeyHex: aesKey.toString("hex"),
    iv: iv.toString("base64url"),
    envelope,
    expectedPayload: payload,
  };

  mkdirSync(dirname(outputPath), { recursive: true });
  writeFileSync(outputPath, JSON.stringify(vector, null, 2) + "\n", "utf8");
  console.log(`Wrote vector to ${outputPath}`);
  console.log(`TV fingerprint: ${tvFingerprint}`);
}

main().catch((error) => {
  console.error(error);
  process.exit(1);
});
