# Connected IdealPlayer (v2)

Static companion site for optional Android TV playlist setup, deployed on Netlify at
`https://idealplayer.netlify.app` alongside the v2 Netlify Functions API.

## Supported Sources

- Xtream / Portal credentials
- M3U / M3U8 URL
- Local M3U file (max 5 MB plaintext, gzipped and encrypted to at most 4 MB ciphertext)
- Optional EPG URL and startup/EPG preferences

## Security Model

- **End-to-end encryption**: Payloads (`version: 2`) are gzipped (`CompressionStream("gzip")`) and
  encrypted in the browser with WebCrypto (`ECDH P-256` -> `HKDF-SHA256` -> `AES-256-GCM`). The
  Netlify relay stores only temporary ciphertext.
- **QR key binding**: QR links use `https://idealplayer.netlify.app/?code=<CODE>#k=<tvPublicKey>`.
  The key stays in the URL fragment (never sent to any server) and is cross-checked against
  `GET /api/v2/pairings/:code/key`; any mismatch blocks submission.
- **Manual code verification**: Typing a code without `#k=` displays the 6-character key
  fingerprint and requires explicit user confirmation against the TV screen before submitting.
- **Same-origin API**: All requests target relative `/api/v2/pairings/...` paths. URL query
  parameters never select an API destination.
- **No logging & short retention**: Records expire after 10 minutes, are deleted on TV `DELETE`
  ACK, and are swept every 15 minutes by `netlify/functions/purge-pairings.mjs`.

## Local Development & Tests

Run from the repository root:

```bash
npm ci
npm test
npx netlify dev
```

Full architecture, threat model, deployment steps, and smoke tests live in
[`docs/connected-setup-netlify.md`](../../docs/connected-setup-netlify.md).
