// Connected IdealPlayer v2 browser + Node WebCrypto helpers.
// Protocol: ECDH P-256 -> HKDF-SHA256 -> gzip -> AES-256-GCM.
(function (root, factory) {
  const api = factory();
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
  if (root) {
    root.IdealPlayerCrypto = api;
  }
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  "use strict";

  const PAIRING_CODE_LENGTH = 8;
  const PAIRING_FINGERPRINT_LENGTH = 6;
  const PAIRING_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const HKDF_INFO = "idealplayer-connected-v2";
  const AAD_PREFIX = "idealplayer-connected-v2|";
  const PUBLIC_KEY_RAW_BYTES = 65;
  const IV_BYTES = 12;
  const MAX_CIPHERTEXT_BYTES = 4 * 1024 * 1024;
  const BASE64URL_PATTERN = /^[A-Za-z0-9_-]+$/;

  const textEncoder = new TextEncoder();
  const textDecoder = new TextDecoder("utf-8", { fatal: true });

  function getCrypto() {
    if (!globalThis.crypto || !globalThis.crypto.subtle) {
      throw new Error("Tarayıcınız WebCrypto şifrelemesini desteklemiyor.");
    }
    return globalThis.crypto;
  }

  function bytesToBase64Url(bytes) {
    const view = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    if (typeof Buffer !== "undefined") {
      return Buffer.from(view.buffer, view.byteOffset, view.byteLength).toString("base64url");
    }
    let binary = "";
    const chunkSize = 0x8000;
    for (let offset = 0; offset < view.length; offset += chunkSize) {
      const slice = view.subarray(offset, offset + chunkSize);
      binary += String.fromCharCode.apply(null, slice);
    }
    return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  function base64UrlToBytes(encoded) {
    if (typeof encoded !== "string" || encoded.length === 0) {
      throw new Error("Geçersiz base64url verisi.");
    }
    if (encoded.length % 4 === 1 || !BASE64URL_PATTERN.test(encoded)) {
      throw new Error("Geçersiz base64url verisi.");
    }
    let bytes;
    if (typeof Buffer !== "undefined") {
      const buf = Buffer.from(encoded, "base64url");
      bytes = new Uint8Array(buf.buffer, buf.byteOffset, buf.byteLength);
    } else {
      const padded = encoded.replace(/-/g, "+").replace(/_/g, "/") +
        "=".repeat((4 - (encoded.length % 4)) % 4);
      const binary = atob(padded);
      bytes = new Uint8Array(binary.length);
      for (let i = 0; i < binary.length; i += 1) {
        bytes[i] = binary.charCodeAt(i);
      }
    }
    if (bytesToBase64Url(bytes) !== encoded) {
      throw new Error("Geçersiz base64url kodlaması.");
    }
    return bytes;
  }

  function encodeBase32PairingAlphabet(bytes) {
    const view = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    let buffer = 0;
    let bitsLeft = 0;
    let output = "";
    for (let i = 0; i < view.length; i += 1) {
      buffer = (buffer << 8) | view[i];
      bitsLeft += 8;
      while (bitsLeft >= 5) {
        bitsLeft -= 5;
        output += PAIRING_ALPHABET[(buffer >>> bitsLeft) & 0x1f];
      }
    }
    if (bitsLeft > 0) {
      output += PAIRING_ALPHABET[(buffer << (5 - bitsLeft)) & 0x1f];
    }
    return output;
  }

  function normalizePairingCodeStrict(code) {
    const normalized = String(code || "").trim().toUpperCase();
    if (normalized.length !== PAIRING_CODE_LENGTH) {
      throw new Error("TV kodu 8 karakter olmalı.");
    }
    for (let i = 0; i < normalized.length; i += 1) {
      if (!PAIRING_ALPHABET.includes(normalized[i])) {
        throw new Error("TV kodu geçersiz karakter içeriyor.");
      }
    }
    return normalized;
  }

  async function importTvPublicKey(encodedPublicKey) {
    const raw = base64UrlToBytes(encodedPublicKey);
    if (raw.length !== PUBLIC_KEY_RAW_BYTES || raw[0] !== 0x04) {
      throw new Error("TV güvenlik anahtarı geçersiz.");
    }
    const cryptoApi = getCrypto();
    const key = await cryptoApi.subtle.importKey(
      "raw",
      raw,
      { name: "ECDH", namedCurve: "P-256" },
      true,
      [],
    );
    return { key, raw };
  }

  async function computePublicKeyFingerprint(publicKeyOrRaw) {
    const raw = typeof publicKeyOrRaw === "string"
      ? base64UrlToBytes(publicKeyOrRaw)
      : (publicKeyOrRaw instanceof Uint8Array ? publicKeyOrRaw : new Uint8Array(publicKeyOrRaw));
    if (raw.length !== PUBLIC_KEY_RAW_BYTES || raw[0] !== 0x04) {
      throw new Error("TV güvenlik anahtarı geçersiz.");
    }
    const cryptoApi = getCrypto();
    const digest = new Uint8Array(await cryptoApi.subtle.digest("SHA-256", raw));
    return encodeBase32PairingAlphabet(digest).slice(0, PAIRING_FINGERPRINT_LENGTH);
  }

  async function gzipBytes(plainBytes) {
    if (typeof CompressionStream !== "function") {
      throw new Error("Tarayıcınız sıkıştırma (CompressionStream) özelliğini desteklemiyor.");
    }
    const stream = new Blob([plainBytes]).stream().pipeThrough(new CompressionStream("gzip"));
    const compressedBuffer = await new Response(stream).arrayBuffer();
    return new Uint8Array(compressedBuffer);
  }

  async function gunzipBytes(compressedBytes) {
    if (typeof DecompressionStream !== "function") {
      throw new Error("Tarayıcınız açma (DecompressionStream) özelliğini desteklemiyor.");
    }
    const stream = new Blob([compressedBytes]).stream().pipeThrough(new DecompressionStream("gzip"));
    const decompressedBuffer = await new Response(stream).arrayBuffer();
    return new Uint8Array(decompressedBuffer);
  }

  async function deriveAesKey(privateKey, peerPublicKey, pairingCode, keyUsages) {
    const cryptoApi = getCrypto();
    const normalizedCode = normalizePairingCodeStrict(pairingCode);
    const sharedBits = await cryptoApi.subtle.deriveBits(
      { name: "ECDH", public: peerPublicKey },
      privateKey,
      256,
    );
    const hkdfKey = await cryptoApi.subtle.importKey(
      "raw",
      sharedBits,
      "HKDF",
      false,
      ["deriveKey", "deriveBits"],
    );
    const aesKey = await cryptoApi.subtle.deriveKey(
      {
        name: "HKDF",
        hash: "SHA-256",
        salt: textEncoder.encode(normalizedCode),
        info: textEncoder.encode(HKDF_INFO),
      },
      hkdfKey,
      { name: "AES-GCM", length: 256 },
      false,
      keyUsages,
    );
    return { aesKey, sharedSecret: new Uint8Array(sharedBits) };
  }

  async function encryptPayload(payloadObject, tvPublicKeyBase64Url, pairingCode, options = {}) {
    const cryptoApi = getCrypto();
    const normalizedCode = normalizePairingCodeStrict(pairingCode);
    const { key: tvPublicKey } = await importTvPublicKey(tvPublicKeyBase64Url);

    const ephemeralKeyPair = options.ephemeralKeyPair ?? await cryptoApi.subtle.generateKey(
      { name: "ECDH", namedCurve: "P-256" },
      false,
      ["deriveBits"],
    );
    const ephemeralRawPublic = new Uint8Array(
      await cryptoApi.subtle.exportKey("raw", ephemeralKeyPair.publicKey),
    );

    const iv = options.iv
      ? new Uint8Array(options.iv)
      : cryptoApi.getRandomValues(new Uint8Array(IV_BYTES));
    if (iv.length !== IV_BYTES) {
      throw new Error("IV 12 bayt olmalı.");
    }

    const { aesKey } = await deriveAesKey(
      ephemeralKeyPair.privateKey,
      tvPublicKey,
      normalizedCode,
      ["encrypt"],
    );

    const jsonBytes = textEncoder.encode(JSON.stringify(payloadObject));
    const compressedBytes = options.compressedBytes
      ? new Uint8Array(options.compressedBytes)
      : await gzipBytes(jsonBytes);

    const aad = textEncoder.encode(`${AAD_PREFIX}${normalizedCode}`);
    const ciphertextBuffer = await cryptoApi.subtle.encrypt(
      {
        name: "AES-GCM",
        iv,
        additionalData: aad,
        tagLength: 128,
      },
      aesKey,
      compressedBytes,
    );
    const ciphertextBytes = new Uint8Array(ciphertextBuffer);
    if (ciphertextBytes.length > MAX_CIPHERTEXT_BYTES) {
      const error = new Error(
        "Sıkıştırılmış veri 4 MB sınırını aşıyor. Daha küçük bir M3U dosyası seçin veya M3U URL kullanın.",
      );
      error.code = "CIPHERTEXT_TOO_LARGE";
      throw error;
    }

    return {
      ephemeralPublicKey: bytesToBase64Url(ephemeralRawPublic),
      iv: bytesToBase64Url(iv),
      ciphertext: bytesToBase64Url(ciphertextBytes),
    };
  }

  async function decryptEnvelope(envelope, tvPrivateKey, pairingCode) {
    const cryptoApi = getCrypto();
    const normalizedCode = normalizePairingCodeStrict(pairingCode);
    const { key: ephemeralPublicKey } = await importTvPublicKey(envelope.ephemeralPublicKey);
    const iv = base64UrlToBytes(envelope.iv);
    if (iv.length !== IV_BYTES) {
      throw new Error("Geçersiz IV uzunluğu.");
    }
    const ciphertext = base64UrlToBytes(envelope.ciphertext);
    const { aesKey } = await deriveAesKey(
      tvPrivateKey,
      ephemeralPublicKey,
      normalizedCode,
      ["decrypt"],
    );
    const aad = textEncoder.encode(`${AAD_PREFIX}${normalizedCode}`);
    const compressedBuffer = await cryptoApi.subtle.decrypt(
      {
        name: "AES-GCM",
        iv,
        additionalData: aad,
        tagLength: 128,
      },
      aesKey,
      ciphertext,
    );
    const jsonBytes = await gunzipBytes(new Uint8Array(compressedBuffer));
    return JSON.parse(textDecoder.decode(jsonBytes));
  }

  return {
    PAIRING_CODE_LENGTH,
    PAIRING_FINGERPRINT_LENGTH,
    PAIRING_ALPHABET,
    HKDF_INFO,
    AAD_PREFIX,
    PUBLIC_KEY_RAW_BYTES,
    IV_BYTES,
    MAX_CIPHERTEXT_BYTES,
    bytesToBase64Url,
    base64UrlToBytes,
    encodeBase32PairingAlphabet,
    normalizePairingCodeStrict,
    importTvPublicKey,
    computePublicKeyFingerprint,
    gzipBytes,
    gunzipBytes,
    deriveAesKey,
    encryptPayload,
    decryptEnvelope,
  };
});
