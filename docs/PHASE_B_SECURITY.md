# Phase B güvenlik ve veri bütünlüğü doğrulaması

Phase B, A planının doğrulama laboratuvarının üzerine kaynak içeriğinin güvenilir bir snapshot
olarak alınmasını, ebeveyn erişim politikasını, uygulama sahipliğindeki playlist dosyalarını ve
Connected IdealPlayer sınırlarını ekler.

## Tamamlanan kontroller

- M3U parser; HTML/JSON hata gövdelerini, geçersiz akış URI'lerini, HLS manifest belgelerini,
  yarım EXTINF kayıtlarını, okunma/transport hatalarını ve boyut sınırını güvenli bir hata olarak
  yükseltir. `PlaylistRepository` doğrulama ve cancellation kontrolünden önce mevcut Room
  snapshot'ını silmez; başarısız kaynak katalog, favori, ilerleme ve geçmiş satırlarını korur.
- PIN ve ebeveyn ayarları uygulamaya özel `idealplayer_parental_v2` tercihlerinde tutulur; PBKDF2 PIN
  özeti, sağlayıcı kimlik bilgileriyle aynı Android Keystore AES-GCM zarfıyla sarılır. Kullanımdan
  kalkan `EncryptedSharedPreferences` dosyası ilk açılışta bir kez taşınır ve silinir.
  Yönetim işlemleri kısa ömürlü, bellekteki doğrulama yetkisi ister; mevcut PIN olmadan PIN değişimi,
  kilit değişimi, kategori düzenleme ve PIN silme yapılamaz. Başarısız denemelerde kilitleme vardır.
  PIN hiç kurulmadıysa güvenli anahtarın kaybı içeriği kilitlemez; PIN kuruluysa korunan içerik kilitli
  kalır ve sıfırlama ancak cihazdaki oynatma listeleri silinerek yapılabilir (kilidi atlatmayı önler).
- Canlı, film, dizi, bölüm, arama, kategori, favori, geçmiş, devam etme, detay ve oynatma/resume
  yolları `ContentAccessRepository` üzerinden depolanan içerik kimliği ve kategoriyle denetlenir.
  Politika veya katalog kimliği değişince açık akışlar yeniden değerlendirilir; engellenen oynatma
  durdurulur ve retry/fallback yolları kapanır.
- Connected file kaynakları rastgele uygulama sahipli UUID dosya kimliğiyle, AES-GCM envelope olarak
  yazılır. Atomik `.partial` yazımı, canonical-path sahiplik kontrolü, boyut sınırı ve son referans
  silme uygulanır; SAF/legacy kullanıcı yollarına dokunulmaz. Aynı görünen iki import birbirinin
  kaynağını değiştiremez.
- Connected IdealPlayer v2, Netlify Functions + strong-consistency Netlify Blobs üzerinde uçtan
  uca şifreli (ECDH P-256 + HKDF-SHA256 + gzip + AES-256-GCM) protokolle yeniden uygulanmıştır.
  Companion web sayfası same-origin `/api/v2/...` uçlarını kullanır, query string'den API hedefi
  kabul etmez, insecure/userinfo URL'leri reddeder, QR `#k=` anahtarını sunucu `/key` yanıtıyla
  karşılaştırır ve elle kod girişinde 6 karakterli parmak izi onayı zorunlu kılar. TV tarafı
  32 baytlık `claimSecret` ile poll/DELETE yapar, kaydetmeden önce yalnızca ad/tür/sunucu host
  bilgisini gösteren onay diyaloğu açar ve 15 dakikalık zamanlanmış purge işlevi süresi dolan
  kayıtları temizler. Release build'lerinde özellik varsayılan olarak kapalıdır ve yalnızca canlı
  dağıtım doğrulandıktan sonra `-PconnectedSetupV2Verified=true` ile açılır.

## Kanıt komutları

```sh
python3 -m unittest discover -s scripts/tests -v
npm ci && npm test
./gradlew testDebugUnitTest --rerun-tasks --max-workers=2 --no-parallel --console=plain
./gradlew lintDebug --rerun-tasks --max-workers=2 --no-parallel --console=plain
./gradlew assembleDebug --rerun-tasks --max-workers=2 --no-parallel --console=plain
```

Odaklı Android koşusu M3U, ConnectedSetup, playlist güvenliği, ContentAccess, parental manager ve
Player erişim regresyonlarını kapsar. `build/phase-b-2026-09-07/` altında bu koşuların logları ve
önceki A kaynak hash manifesti tutulur; bu klasör build çıktısıdır ve çalışma ağacındaki mevcut
kullanıcı değişikliklerinin yerine geçmez. Son doğrulama özeti ve güncel APK/AAB SHA-256 değerleri
`build/phase-b-2026-09-07/final-status.json` dosyasındadır.

## 8 Ekim — büyük kataloglarda şifreli toplu kayıt

Tekil hesap bilgileri ve eski kayıtlar `enc:v1:` biçiminde okunmaya devam eder. Yeni toplu
kanal/film/bölüm kayıtları `enc:v2:` kullanır: her sınırlı grup için rastgele AES-256 anahtarı,
Android Keystore anahtarıyla AES-GCM kullanılarak sarılır. Her satır kendi rastgele IV'sine ve
doğrulama etiketine sahiptir; sarılmış anahtar satırla birlikte saklanır. Anahtar sarmalama ve
veri şifreleme için ayrı AAD kullanılır. Açık anahtar dosyası veya açık yayın adresi yazılmaz.
En fazla sekiz doğrulanmış grup anahtarı süreç belleğinde tutulur; yeni süreç anahtarları
yeniden Keystore üzerinden açar. Tekil v1 kayıtlar otomatik olarak topluca yeniden yazılmaz.

Geçici import veritabanı ise yalnızca o import boyunca bellekte yaşayan bağımsız bir AES-GCM
anahtarı kullanır. Yayınlama sırasında v2 kalıcı zarfa dönüştürülür. Eski M3U URL kimlikleri
birleştirme için açılır; Xtream sağlayıcı kimliği mevcutsa önceki URL'yi açmaya gerek yoktur.
Migration sorguları iki zarf sürümünü de tanır. Eski, v2 desteği olmayan APK'ya geri dönüş bu
yeni kayıtları okuyamaz; sürüm düşürme kabulü verilmemiştir.

Testler yeni süreç benzeri okuyucuda geri açmayı, tek donanım sarmalama işlemini, her alanın
bozulmasına karşı reddi, farklı anahtarla açamama durumunu, sınırlı önbelleği, karışık v1/v2
migration'ı ve mevcut favori/ilerleme kimliklerinin korunmasını kapsar.

## Açık dağıtım önkoşulu (uzaktan kurulum)

Connected IdealPlayer v2, uçtan uca şifreleme (ECDH P-256 + HKDF-SHA256 + AES-256-GCM),
owner-authenticated `claimSecret` + `DELETE` ACK, same-origin Netlify dağıtımı, `config.rateLimit`,
on-TV onay diyaloğu ve 15 dakikalık zamanlanmış purge işleviyle uygulanmıştır (bkz.
`docs/connected-setup-netlify.md`). Debug build'lerinde test için etkindir; release dağıtımında
ise yalnızca canlı Netlify dağıtımı duman testleriyle doğrulandıktan sonra
`-PconnectedSetupV2Verified=true` Gradle parametresiyle açılır.
