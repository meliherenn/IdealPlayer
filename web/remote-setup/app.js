// app.js - Connected IdealPlayer v2 web controller (E2EE via WebCrypto, same-origin Netlify API)

const PAIRING_CODE_LENGTH = 8;
const PAIRING_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const PAYLOAD_VERSION = 2;
const MAX_PLAYLIST_BYTES = 5 * 1024 * 1024;
const API_BASE_PATH = "/api/v2";

// Protocol v2 uses end-to-end encryption (ECDH P-256 + HKDF-SHA256 + AES-256-GCM) with
// same-origin Netlify endpoints. Query parameters never select or override the API target.
const REMOTE_SETUP_ENABLED = true;

const cryptoLib = globalThis.IdealPlayerCrypto;
const params = new URLSearchParams(window.location.search);

const form = document.querySelector("#setupForm");
const tabs = [...document.querySelectorAll(".tab")];
const fields = [...document.querySelectorAll(".mode-fields")];
const pairingCode = document.querySelector("#pairingCode");
const pairingState = document.querySelector("#pairingState");
const fingerprintPanel = document.querySelector("#fingerprintPanel");
const fingerprintValue = document.querySelector("#fingerprintValue");
const fingerprintHint = document.querySelector("#fingerprintHint");
const fingerprintConfirmRow = document.querySelector("#fingerprintConfirmRow");
const fingerprintConfirm = document.querySelector("#fingerprintConfirm");
const submitButton = document.querySelector("#submitButton");
const resultCard = document.querySelector("#resultCard");
const resultTitle = document.querySelector("#resultTitle");
const resultText = document.querySelector("#resultText");
const fileInput = document.querySelector("#m3uFile");
const fileTitle = document.querySelector("#fileTitle");
const fileMeta = document.querySelector("#fileMeta");

const qrCodeFromUrl = normalizePairingCode(params.get("code") || params.get("pair") || "");
const qrKeyFromHash = extractFragmentKey(window.location.hash || "");

const setup = {
  mode: "xtream",
  file: null,
  activeCode: "",
  tvPublicKey: null,
  fingerprint: "",
  keyStatus: "idle", // idle | loading | verified_qr | manual | mismatch | not_found | expired | used | rate_limited | error
  keyFetchSeq: 0,
  keyFetchPromise: null,
  submitting: false,
};

if (qrCodeFromUrl) {
  pairingCode.value = qrCodeFromUrl;
  updatePairingState();
  if (REMOTE_SETUP_ENABLED && isPairingCodeReady(pairingCode.value)) {
    fetchPairingKey(pairingCode.value);
  }
}

tabs.forEach((tab) => {
  tab.addEventListener("click", () => setMode(tab.dataset.mode));
});

let pairingCheckTimeout = null;

pairingCode.addEventListener("input", () => {
  pairingCode.value = normalizePairingCode(pairingCode.value);
  resetKeyState();
  updatePairingState();

  clearTimeout(pairingCheckTimeout);
  if (REMOTE_SETUP_ENABLED && isPairingCodeReady(pairingCode.value)) {
    pairingCheckTimeout = setTimeout(() => {
      fetchPairingKey(pairingCode.value);
    }, 350);
  }
});

if (fingerprintConfirm) {
  fingerprintConfirm.addEventListener("change", () => {
    updateSubmitAvailability();
  });
}

fileInput.addEventListener("change", async () => {
  if (!REMOTE_SETUP_ENABLED) return;
  const [file] = fileInput.files || [];
  if (!file) {
    setup.file = null;
    fileTitle.textContent = "M3U dosyası seç";
    fileMeta.textContent = "Dosya tarayıcıda sıkıştırılıp şifrelenerek TV’ye gönderilir.";
    return;
  }

  if (file.size > MAX_PLAYLIST_BYTES) {
    fileInput.value = "";
    setup.file = null;
    setResult("Dosya çok büyük", "M3U dosyası 5 MB sınırını aşıyor.", "error");
    return;
  }

  const text = await file.text();
  if (new Blob([text]).size > MAX_PLAYLIST_BYTES) {
    fileInput.value = "";
    setup.file = null;
    setResult("Dosya çok büyük", "M3U dosyası UTF-8 olarak 5 MB sınırını aşıyor.", "error");
    return;
  }
  setup.file = {
    name: file.name,
    size: file.size,
    content: text,
    lineCount: text.split(/\r?\n/).length,
  };
  fileTitle.textContent = file.name;
  fileMeta.textContent = `${formatBytes(file.size)} • ${setup.file.lineCount} satır`;
});

document.querySelector("#clearButton").addEventListener("click", () => {
  form.reset();
  setMode("xtream");
  setup.file = null;
  fileTitle.textContent = "M3U dosyası seç";
  fileMeta.textContent = "Dosya tarayıcıda sıkıştırılıp şifrelenerek TV’ye gönderilir.";
  if (fingerprintConfirm) fingerprintConfirm.checked = false;
  updateSubmitAvailability();
  setResult("Hazır", "TV kodu ve kaynak bilgileri girildiğinde şifreli kurulum paketi hazırlanır.", "");
});

form.addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!REMOTE_SETUP_ENABLED) {
    setResult("Uzaktan kurulum kullanılamıyor", "Listenizi IdealPlayer uygulamasından ekleyebilirsiniz.", "error");
    return;
  }
  if (setup.submitting) return;

  try {
    const code = normalizePairingCode(pairingCode.value);
    if (!isPairingCodeReady(code)) {
      throw new Error("TV kodu 8 karakter olmalı.");
    }

    if (setup.activeCode === code && setup.keyStatus === "loading" && setup.keyFetchPromise) {
      await setup.keyFetchPromise;
    } else if (setup.activeCode !== code || ["idle", "error", "rate_limited"].includes(setup.keyStatus)) {
      await fetchPairingKey(code);
    }

    ensurePairingReadyForSubmit(code);

    const payload = buildPayload(new FormData(form));
    validatePayload(payload);

    if (!cryptoLib) {
      throw new Error("Şifreleme modülü yüklenemedi. Sayfayı yenileyip tekrar deneyin.");
    }

    setup.submitting = true;
    updateSubmitAvailability();
    setResult("Şifreleniyor...", "Kurulum verileri sıkıştırılıp uçtan uca şifreleniyor...", "loading");

    const envelope = await cryptoLib.encryptPayload(payload, setup.tvPublicKey, code);

    setResult("Gönderiliyor...", "Şifreli kurulum paketi TV’ye gönderiliyor...", "loading");

    const response = await fetch(buildSameOriginApiPath(`/pairings/${encodeURIComponent(code)}/payload`), {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(envelope),
      credentials: "omit",
      cache: "no-store",
      referrerPolicy: "no-referrer",
    });

    if (response.ok) {
      setup.keyStatus = "used";
      setup.tvPublicKey = null;
      pairingState.textContent = "Gönderildi";
      pairingState.className = "status-chip ready";
      setResult(
        "TV’ye şifreli olarak gönderildi",
        "TV ekranında gelen liste bilgilerini onaylayarak kurulumu tamamlayın.",
        "success",
      );
      return;
    }

    if (response.status === 409) {
      setup.keyStatus = "used";
      setup.tvPublicKey = null;
      pairingState.textContent = "Kullanıldı";
      pairingState.className = "status-chip error";
      setResult(
        "Kod zaten kullanıldı",
        "Bu eşleştirme kodu daha önce kullanıldı. TV’de yeni bir kod oluşturun.",
        "error",
      );
      return;
    }

    if (response.status === 410) {
      setup.keyStatus = "expired";
      setup.tvPublicKey = null;
      pairingState.textContent = "Süre Doldu";
      pairingState.className = "status-chip error";
      setResult(
        "Oturum süresi doldu",
        "Eşleştirme kodunun süresi doldu. TV’de yeni bir kod oluşturun.",
        "error",
      );
      return;
    }

    if (response.status === 404) {
      setup.keyStatus = "not_found";
      setup.tvPublicKey = null;
      pairingState.textContent = "Kod Bulunamadı";
      pairingState.className = "status-chip error";
      setResult(
        "Kod bulunamadı",
        "TV kodu bulunamadı veya oturum kapatıldı. TV’de yeni bir kod oluşturun.",
        "error",
      );
      return;
    }

    if (response.status === 413) {
      setResult(
        "Veri çok büyük",
        "Sıkıştırılmış ve şifrelenmiş veri 4 MB sınırını aşıyor. Daha küçük bir M3U dosyası seçin veya M3U URL kullanın.",
        "error",
      );
      return;
    }

    if (response.status === 429) {
      setResult(
        "Çok fazla istek",
        "Kısa sürede çok fazla deneme yapıldı. Lütfen biraz bekleyip tekrar deneyin.",
        "error",
      );
      return;
    }

    setResult(
      "Gönderim başarısız",
      "Kurulum paketi gönderilemedi. Lütfen tekrar deneyin.",
      "error",
    );
  } catch (error) {
    if (error && error.name === "TypeError") {
      console.error("Kurulum paketi gönderimi başarısız.");
      setResult(
        "Bağlantı hatası",
        "Sunucuya bağlanılamadı. İnternet bağlantınızı kontrol edip tekrar deneyin.",
        "error",
      );
    } else if (error && error.code === "CIPHERTEXT_TOO_LARGE") {
      setResult("Veri çok büyük", error.message, "error");
    } else {
      setResult("Kontrol gerekli", error && error.message ? error.message : "İşlem tamamlanamadı.", "error");
    }
  } finally {
    setup.submitting = false;
    updateSubmitAvailability();
  }
});

function setMode(mode) {
  setup.mode = mode;
  tabs.forEach((tab) => {
    const active = tab.dataset.mode === mode;
    tab.classList.toggle("active", active);
    tab.setAttribute("aria-selected", String(active));
  });
  fields.forEach((group) => {
    group.classList.toggle("active", group.dataset.fields === mode);
  });
}

function activeFragmentKeyForCode(code) {
  if (!qrKeyFromHash || !qrCodeFromUrl) return "";
  return code === qrCodeFromUrl ? qrKeyFromHash : "";
}

function resetKeyState() {
  setup.keyFetchSeq += 1;
  setup.activeCode = "";
  setup.tvPublicKey = null;
  setup.fingerprint = "";
  setup.keyStatus = "idle";
  if (fingerprintConfirm) fingerprintConfirm.checked = false;
  hideFingerprintPanel();
  updateSubmitAvailability();
}

function updatePairingState() {
  const ready = isPairingCodeReady(pairingCode.value);
  pairingState.textContent = ready ? "Kontrol ediliyor" : "Bekliyor";
  pairingState.className = "status-chip";
}

function hideFingerprintPanel() {
  if (!fingerprintPanel) return;
  fingerprintPanel.hidden = true;
  fingerprintPanel.className = "fingerprint-panel";
  if (fingerprintValue) fingerprintValue.textContent = "------";
  if (fingerprintHint) fingerprintHint.textContent = "";
  if (fingerprintConfirmRow) fingerprintConfirmRow.hidden = true;
}

function showFingerprintPanel({ fingerprint, mode, hint }) {
  if (!fingerprintPanel) return;
  fingerprintPanel.hidden = false;
  fingerprintPanel.className = "fingerprint-panel";
  if (mode === "verified_qr") fingerprintPanel.classList.add("verified");
  if (mode === "mismatch") fingerprintPanel.classList.add("error");
  if (fingerprintValue) fingerprintValue.textContent = fingerprint || "------";
  if (fingerprintHint) fingerprintHint.textContent = hint || "";
  if (fingerprintConfirmRow) fingerprintConfirmRow.hidden = mode !== "manual";
}

function updateSubmitAvailability() {
  if (!submitButton) return;
  if (!REMOTE_SETUP_ENABLED) {
    submitButton.disabled = true;
    return;
  }
  const blocked =
    setup.submitting ||
    setup.keyStatus === "mismatch" ||
    setup.keyStatus === "expired" ||
    setup.keyStatus === "used" ||
    setup.keyStatus === "not_found";
  submitButton.disabled = blocked;
}

async function fetchPairingKey(rawCode) {
  const promise = fetchPairingKeyInternal(rawCode);
  setup.keyFetchPromise = promise;
  return promise;
}

async function fetchPairingKeyInternal(rawCode) {
  const code = normalizePairingCode(rawCode ?? pairingCode.value);
  if (!REMOTE_SETUP_ENABLED || !isPairingCodeReady(code)) {
    resetKeyState();
    updatePairingState();
    return;
  }

  const seq = ++setup.keyFetchSeq;
  setup.activeCode = code;
  setup.tvPublicKey = null;
  setup.fingerprint = "";
  setup.keyStatus = "loading";
  if (fingerprintConfirm) fingerprintConfirm.checked = false;
  pairingState.textContent = "Doğrulanıyor";
  pairingState.className = "status-chip";
  updateSubmitAvailability();

  try {
    const response = await fetch(buildSameOriginApiPath(`/pairings/${encodeURIComponent(code)}/key`), {
      method: "GET",
      credentials: "omit",
      cache: "no-store",
      referrerPolicy: "no-referrer",
    });

    if (seq !== setup.keyFetchSeq) return;

    if (response.status === 404) {
      setup.keyStatus = "not_found";
      hideFingerprintPanel();
      pairingState.textContent = "Kod Bulunamadı";
      pairingState.className = "status-chip error";
      setResult(
        "Kod bulunamadı",
        "TV kodu bulunamadı veya süresi doldu. TV’de yeni bir kod oluşturun.",
        "error",
      );
      updateSubmitAvailability();
      return;
    }

    if (response.status === 410) {
      setup.keyStatus = "expired";
      hideFingerprintPanel();
      pairingState.textContent = "Süre Doldu";
      pairingState.className = "status-chip error";
      setResult(
        "Oturum süresi doldu",
        "Eşleştirme kodunun süresi doldu. TV’de yeni bir kod oluşturun.",
        "error",
      );
      updateSubmitAvailability();
      return;
    }

    if (response.status === 409) {
      setup.keyStatus = "used";
      hideFingerprintPanel();
      pairingState.textContent = "Kullanıldı";
      pairingState.className = "status-chip error";
      setResult(
        "Kod zaten kullanıldı",
        "Bu eşleştirme kodu daha önce kullanıldı. TV’de yeni bir kod oluşturun.",
        "error",
      );
      updateSubmitAvailability();
      return;
    }

    if (response.status === 429) {
      setup.keyStatus = "rate_limited";
      hideFingerprintPanel();
      pairingState.textContent = "Çok Fazla İstek";
      pairingState.className = "status-chip error";
      setResult(
        "Çok fazla istek",
        "Kısa sürede çok fazla deneme yapıldı. Bir dakika bekleyip gönder düğmesine yeniden basın.",
        "error",
      );
      updateSubmitAvailability();
      return;
    }

    if (!response.ok) {
      throw new Error(`HTTP ${response.status}`);
    }

    const data = await response.json();
    const serverKey = typeof data?.publicKey === "string" ? data.publicKey : "";
    if (!cryptoLib) {
      throw new Error("crypto_unavailable");
    }
    await cryptoLib.importTvPublicKey(serverKey);

    const fragmentKey = activeFragmentKeyForCode(code);
    if (fragmentKey) {
      let fragmentKeyValid = false;
      try {
        await cryptoLib.importTvPublicKey(fragmentKey);
        fragmentKeyValid = true;
      } catch {
        fragmentKeyValid = false;
      }

      if (!fragmentKeyValid || fragmentKey !== serverKey) {
        setup.keyStatus = "mismatch";
        setup.tvPublicKey = null;
        pairingState.textContent = "Anahtar Hatası";
        pairingState.className = "status-chip error";
        showFingerprintPanel({
          fingerprint: "HATA",
          mode: "mismatch",
          hint: "QR koddaki anahtar sunucudaki oturumla eşleşmedi. Güvenliğiniz için devam edilemiyor.",
        });
        setResult(
          "Güvenlik doğrulaması başarısız",
          "QR koddaki güvenlik anahtarı sunucu oturumuyla uyuşmuyor. TV ekranından yeni bir QR kod okutun.",
          "error",
        );
        updateSubmitAvailability();
        return;
      }

      const fingerprint = await cryptoLib.computePublicKeyFingerprint(fragmentKey);
      if (seq !== setup.keyFetchSeq) return;
      setup.tvPublicKey = fragmentKey;
      setup.fingerprint = fingerprint;
      setup.keyStatus = "verified_qr";
      pairingState.textContent = "TV Bağlı";
      pairingState.className = "status-chip ready";
      showFingerprintPanel({
        fingerprint,
        mode: "verified_qr",
        hint: "QR anahtarı doğrulandı. Bilgileriniz TV’ye uçtan uca şifreli gönderilir.",
      });
      setResult(
        "Bağlantı doğrulandı",
        "Kaynak bilgilerini doldurup TV’ye şifreli olarak gönderebilirsiniz.",
        "",
      );
      updateSubmitAvailability();
      return;
    }

    // Manual code entry (no #k= fragment): show fingerprint and require explicit confirmation.
    const fingerprint = await cryptoLib.computePublicKeyFingerprint(serverKey);
    if (seq !== setup.keyFetchSeq) return;
    setup.tvPublicKey = serverKey;
    setup.fingerprint = fingerprint;
    setup.keyStatus = "manual";
    pairingState.textContent = "Onay Bekliyor";
    pairingState.className = "status-chip ready";
    showFingerprintPanel({
      fingerprint,
      mode: "manual",
      hint: "Göndermeden önce bu 6 karakterli parmak izinin TV ekranındakiyle aynı olduğunu doğrulayın.",
    });
    setResult(
      "Güvenlik kodu onayı gerekli",
      "TV ekranındaki parmak izini kontrol edip onay kutusunu işaretleyin.",
      "",
    );
    updateSubmitAvailability();
  } catch (_) {
    if (seq !== setup.keyFetchSeq) return;
    // Browser/network exceptions can contain request URLs or pairing codes.
    console.error("Eşleşme kontrolü başarısız.");
    setup.keyStatus = "error";
    setup.tvPublicKey = null;
    hideFingerprintPanel();
    pairingState.textContent = "Bağlantı Hatası";
    pairingState.className = "status-chip error";
    setResult(
      "Bağlantı hatası",
      "Sunucuya bağlanılamadı. İnternet bağlantınızı kontrol edip tekrar deneyin.",
      "error",
    );
    updateSubmitAvailability();
  }
}

function ensurePairingReadyForSubmit(code) {
  if (setup.keyStatus === "mismatch") {
    throw new Error("QR güvenlik anahtarı sunucu oturumuyla uyuşmuyor. TV’den yeni QR kod okutun.");
  }
  if (setup.keyStatus === "expired") {
    throw new Error("Eşleştirme kodunun süresi doldu. TV’de yeni bir kod oluşturun.");
  }
  if (setup.keyStatus === "used") {
    throw new Error("Bu eşleştirme kodu zaten kullanıldı. TV’de yeni bir kod oluşturun.");
  }
  if (setup.keyStatus === "not_found") {
    throw new Error("TV kodu bulunamadı. TV ekranındaki kodu kontrol edin.");
  }
  if (setup.keyStatus === "rate_limited") {
    throw new Error("Çok fazla istek yapıldı. Lütfen biraz bekleyip tekrar deneyin.");
  }
  if (!setup.tvPublicKey || setup.activeCode !== code) {
    throw new Error("TV oturumu doğrulanamadı. Bağlantınızı kontrol edip tekrar deneyin.");
  }
  if (setup.keyStatus === "manual" && (!fingerprintConfirm || !fingerprintConfirm.checked)) {
    throw new Error("Göndermeden önce TV ekranındaki güvenlik parmak izini onaylayın.");
  }
}

function buildSameOriginApiPath(subpath) {
  const clean = String(subpath || "");
  if (!clean.startsWith("/") || clean.startsWith("//") || clean.includes("://")) {
    throw new Error("Geçersiz API yolu.");
  }
  return `${API_BASE_PATH}${clean}`;
}

function normalizeApiBaseUrl(value) {
  if (!value) return "";
  try {
    const url = new URL(value);
    if (url.protocol !== "https:" || url.username || url.password || url.search || url.hash) return "";
    return url.toString().replace(/\/$/, "");
  } catch (_) {
    return "";
  }
}

function extractFragmentKey(hash) {
  const raw = String(hash || "").replace(/^#/, "");
  if (!raw) return "";
  const hashParams = new URLSearchParams(raw);
  return (hashParams.get("k") || "").trim();
}

function buildPayload(data) {
  const name = String(data.get("name") || "").trim();
  const epgUrl = String(data.get("epgUrl") || "").trim();
  const pairing = normalizePairingCode(pairingCode.value);

  const payload = {
    version: PAYLOAD_VERSION,
    source: "connected-idealplayer",
    pairingCode: pairing,
    playlist: {
      name,
      type: setup.mode,
      epgUrl,
      rememberOnStart: data.get("rememberOnStart") === "on",
      epgAutoSync: data.get("epgAutoSync") === "on",
    },
  };

  if (setup.mode === "xtream") {
    payload.playlist.serverUrl = String(data.get("serverUrl") || "").trim();
    payload.playlist.username = String(data.get("username") || "").trim();
    payload.playlist.password = String(data.get("password") || "");
  }

  if (setup.mode === "m3u") {
    payload.playlist.url = String(data.get("m3uUrl") || "").trim();
  }

  if (setup.mode === "file") {
    payload.playlist.fileName = setup.file?.name || "";
    payload.playlist.fileSize = setup.file?.size || 0;
    payload.playlist.fileContent = setup.file?.content || "";
  }

  return payload;
}

function validatePayload(payload) {
  if (!isPairingCodeReady(payload.pairingCode)) {
    throw new Error("TV kodu 8 karakter olmalı.");
  }

  if (!payload.playlist.name) {
    throw new Error("Liste adı gerekli.");
  }

  if (payload.playlist.epgUrl && !isUrlLike(payload.playlist.epgUrl)) {
    throw new Error("EPG URL geçerli görünmüyor.");
  }

  if (payload.playlist.type === "xtream") {
    if (!isUrlLike(payload.playlist.serverUrl)) throw new Error("Sunucu URL gerekli.");
    if (!payload.playlist.username) throw new Error("Kullanıcı adı gerekli.");
    if (!payload.playlist.password) throw new Error("Şifre gerekli.");
  }

  if (payload.playlist.type === "m3u" && !isUrlLike(payload.playlist.url)) {
    throw new Error("M3U URL gerekli.");
  }

  if (payload.playlist.type === "file") {
    if (!payload.playlist.fileContent) {
      throw new Error("M3U dosyası seçilmeli.");
    }
    if (
      payload.playlist.fileSize > MAX_PLAYLIST_BYTES ||
      new Blob([payload.playlist.fileContent]).size > MAX_PLAYLIST_BYTES
    ) {
      throw new Error("M3U dosyası 5 MB sınırını aşıyor.");
    }
  }
}

function normalizePairingCode(value) {
  return String(value || "")
    .toUpperCase()
    .split("")
    .filter((character) => PAIRING_ALPHABET.includes(character))
    .join("")
    .slice(0, PAIRING_CODE_LENGTH);
}

function isPairingCodeReady(value) {
  return normalizePairingCode(value).length === PAIRING_CODE_LENGTH;
}

function isUrlLike(value) {
  try {
    const url = new URL(value);
    if (url.username || url.password) return false;
    return url.protocol === "http:" || url.protocol === "https:";
  } catch {
    return false;
  }
}

function setResult(title, text, state) {
  resultTitle.textContent = title;
  resultText.textContent = text;
  resultCard.className = "result-card";
  if (state) resultCard.classList.add(state);
}

function formatBytes(bytes) {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

// Disable the whole credential form if remote setup is switched off.
if (!REMOTE_SETUP_ENABLED) {
  document.querySelectorAll("#setupForm input, #setupForm button, #setupForm select, .tab")
    .forEach((control) => { control.disabled = true; });
  setResult("Uzaktan kurulum kullanılamıyor", "Listenizi IdealPlayer uygulamasından ekleyebilirsiniz.", "error");
}
