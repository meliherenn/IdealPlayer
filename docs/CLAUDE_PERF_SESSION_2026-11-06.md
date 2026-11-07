# IdealPlayer — Gerçek cihaz performans oturumu (6 Kasım 2026)

Durum: **6. tur tamamlandı (7 Kasım, 01:45–03:15)**. 1.–5. turlar commit edildi (`89e3e55`, `36c93e8`); 6. tur çalışma ağacında, **commit edilmedi**.
Patch yedekleri: `build/claude-perf-2026-11-06.patch` (1. tur) + `build/claude-perf-2026-11-06-part2.patch` (2. tur, 1. turun üstüne) + `build/claude-perf-2026-11-06-part3.patch` (3. tur) + `build/claude-focus-2026-11-06.patch` (4. tur) + `build/claude-cast-trailer-2026-11-06.patch` (5. tur).

## Ortam
- Cihaz: Xiaomi MiTV-AYFR0 (`soul`), Android 14, armeabi-v7a, 2 GB RAM (swap sürekli ~%80 dolu). ADB adresi değişiyor (1. tur `192.168.1.48`, 2. tur `192.168.1.54:5555`).
- TV'de **Monet launcher erişilebilirlik servisi açık** (`com.klevico.monet/.LauncherAccessibilityService`). Compose, herhangi bir a11y servisi açıkken her odak/kaydırma değişiminde tüm semantik ağacı tarar → ana thread'in ~%30'u.
- Test hesabı (Xtream, max 1 bağlantı): 2.814 canlı kanal / 37 kategori (en büyük 1.060), 10.105 film, 3.393 dizi, XMLTV 44 MB / 110k program / 2.032 kanal.
- Derleme: claude bulut kopyasında `assembleRelease` (R8), `-x lintVital*`, test anahtarıyla imzalı. Maven Central 429 verdiği için `~/.gradle/init.d/mirror.gradle` ile Google aynası (`maven-central.storage-download.googleapis.com`) + Robolectric için `robolectric.dependency.repo.url` kullanıldı.
- Ölçüm: `dumpsys gfxinfo` (UI), `dumpsys SurfaceFlinger --latency 'SurfaceView[...](BLAST)#N'` (video kare boşlukları), `simpleperf record --app` (APK profileable) + R8 mapping ile isim çözme.
- Adil karşılaştırma için her kurulumdan sonra `cmd package compile -f -m speed-profile com.idealplayer.app`.
- APK: ara test/teşhis APK'ları 7 Kasım'da silindi; yalnız `build/claude-ip-fix16.apk` (1.–6. tur, TMDB anahtarlı, test imzalı `com.idealplayer.app`) duruyor ve TV'de kurulu olan bu. Ekran görüntüleri ve TV logları da silindi.

## Bulunan kök nedenler ve yapılan düzeltmeler

| # | Sorun (kanıt) | Düzeltme | Dosya |
|---|---|---|---|
| 1 | **Açılışta 5 sn sonra tam katalog senkronu**, ~12 dk boyunca bir çekirdek %100 + GC; UI ve video bu sürede takılıyor. Profil: `CatalogStateIndex.claim()` %87, neredeyse tamamı SQLite tablo aramaları. Sorgu `... WHERE kind=? AND lookup=? AND claimed=0 ORDER BY source_id DESC LIMIT 1`; `ORDER BY+LIMIT` yüzünden planner (kind, source_id) PK'sini tarıyor → O(n²). | `prior_state_lookup` indeksine `source_id` eklendi. Yerel test: 1000 claim 0,90 sn → 0,002 sn. Cihazda katalog senkronu **~12 dk → ~40 sn** (EPG dahil toplam ~15 dk → ~3,5 dk). | `data/repository/CatalogStateIndex.kt` |
| 2 | Ön plan yenileme eşiği **15 dk** → uygulama her açılışta (çeyrek saatten sonra) tam senkron + EPG yeniden içe aktarımı. | Eşik 6 saat (`CATALOG_FOREGROUND_REFRESH_INTERVAL_MS`). Ayarlar → "Listeyi Yenile" aynen çalışır. **Ürün kararı: istenirse değeri değiştir.** Test güncellendi. | `core/worker/CatalogRefreshWorker.kt`, `CatalogRefreshWorkerTest.kt` |
| 3 | XMLTV içe aktarımında her **program** (110k) için kanal eşleştirme anahtarları baştan hesaplanıyor (NFD normalize + regex + token permütasyonu). EPG ayrıştırması ~3 dk %100 CPU, profilin %44'ü `EpgChannelMatching`. | `epgLookupKeys` için sınırlı (8192) `ConcurrentHashMap` önbellek; streaming parser'da XMLTV kanal id → çözülmüş id önbelleği (display-name eklenince geçersizleşir). Profilde eşleştirme maliyeti kayboldu. | `data/parser/EpgChannelMatching.kt`, `data/parser/XmltvParser.kt` |
| 4 | Canlı TV listesinde her D-pad adımında **ana thread'de** görünür 50 kanal için `epgLookupKeysForChannel` (regex) — profilin ~%8'i. | `LiveTvViewModel.loadEpgForVisibleChannels` artık türetilmiş anahtarları değil girdileri (`VisibleEpgKey`: playlistId,id,epgChannelId,name,streamId) karşılaştırıyor. | `ui/live/LiveTvScreen.kt` |
| 5 | Erişilebilirlik semantik taraması (Monet servisi yüzünden). Ekranda 128 düğüm. | TV kanal satırı, oynatıcı paneli satırı, kategori rayı öğesi ve drawer öğesi `clearAndSetSemantics` ile **tek düğüm** (açıklama, rol, selected, focused, onClick; kanal satırında favori özel eylem). Düğüm sayısı 128 → 61. | `LiveTvScreen.kt` (ChannelListItem), `ui/tv/TvPlayerScreen.kt` (TvPanelOptionRow), `ui/components/TvCategoryComponents.kt`, `ui/components/Drawer.kt` |
| 6 | Önizleme/oynatıcı başlarken **ExoPlayer kur → ~300 ms sonra yok et → tekrar kur** (initialize() VOD profiliyle kuruyor, ardından ayar/LIVE profili yeniden kurulum tetikliyor). | `ExoPlayerEngine.initialize()` artık oynatıcıyı kurmuyor; ilk `play()` doğru profil ve ayarlarla tek seferde kuruyor. Cihazda doğrulandı: önizleme tek Init, tam ekran devri yeni Init yok. | `core/player/ExoPlayerEngine.kt` |
| 7 | **"Kanal listesi baştan geliyor"**: Canlı TV'den Geri ile çıkıp tekrar girince ViewModel + saved state siliniyor → "Tümü" ve ilk kanal. (Menü/drawer ile gidip gelmek zaten koruyordu.) | Süreç ömürlü `LiveBrowseMemory` (@Singleton): son kategori + son odaklanan kanal/indeks, playlist id+sourceRevision'a bağlı. ViewModel başlangıç durumunu senkron buradan alır; ekran saved state yoksa odak çapasını buradan kullanır. Cihazda doğrulandı. Birim testi eklendi. | `ui/live/LiveBrowseMemory.kt` (yeni), `LiveTvScreen.kt`, `LiveBrowseMemoryTest.kt` |

### 2. tur düzeltmeleri

| # | Sorun | Düzeltme | Dosya |
|---|---|---|---|
| 8 | Oynatıcı içi kanal paneli: her D-pad adımında `visualFocusIndex` görünür tüm satırları recompose ediyordu. | Satır başına `derivedStateOf { visualFocusIndex == index }`. | `ui/tv/TvPlayerScreen.kt` (TvOptionPanel) |
| 9 | Panel satırı `clickable` varsayılan ripple'ı odakta ek katman çiziyordu (%6). | `indication = null` (odak görseli zaten renk/çerçeve/ölçek/çubuk). Satır semantiğine `focused` eklendi. | `TvPlayerScreen.kt` (TvPanelOptionRow) |
| 10 | Kanal paneli seçenekleri (1.060'a kadar) her host recompose'unda `channels.map{}` ile yeniden kuruluyordu. | `remember(channels, epgPrograms, currentChannelId)` + `rememberUpdatedState` callback'ler. | `TvPlayerScreen.kt` |
| 11 | Panel açılınca aynı kanal listesi için EPG 2–3 kez sorgulanıyordu. | `PlayerViewModel.loadEpgForChannels` tek kapı: aynı id listesi 30 sn içinde/uçuşta tekrar sorgulanmıyor; `loadChannelBrowser` buna delege ediyor; EPG senkronu sonrası `force = true`. | `ui/player/PlayerViewModel.kt` |
| 12 | Canlı TV: `previewChannel` kök kapsamda okunuyordu → her odak adımında tüm ekran gövdesi + tüm satırlar recompose. | `previewChannelState = derivedStateOf {...}`; satırlarda satır başı `derivedStateOf`; önizleme paneli `IsolatedRecomposeScope` içinde. | `ui/live/LiveTvScreen.kt` |
| 13 | Kararsız testler: `PlayerAccessRefreshTest` (IO'daki işle yarış), `XtreamClientTest` (eşzamanlı katalog çağrılarında tanımsız mock yarışı). | Testlere bekleme (`coVerify(timeout=...)`) / tanımsız katalog çağrıları için IOException stub'ı. | test dosyaları |

## Ölçümler (derlenmiş, aynı protokol)
Canlı TV listesi, 15 aşağı + 15 yukarı, video önizleme yok (gfxinfo):
- Eski: kararlı durumda %76–87 takılan kare, medyan 89–150 ms, p90 150 ms.
- fix4: kararlı durumda %34–40, medyan 48 ms, p90 73–81 ms.
- **fix5/6: kararlı durumda %30–31, medyan 44–46 ms, p90 69–77 ms.**
- Monet servisi kapalıyken (eski sürüm, tek A/B): %77 → %36.

Oynatıcı içi kanal paneli (Ulusal, video arkada): eski %61–80 / 65–77 ms → fix4 %60–77 / 53–81 ms → **fix5/6 %32–40 / medyan 38–46 ms, p90 57–65 ms**.

**Video donması (kullanıcı bildirdi: "ses var, görüntü donuk")** — 50 fps RAW kanal önizlemede oynarken 70 sn sürekli liste kaydırma, SurfaceFlinger ile 2,5 sn pencereler:
- Eski: 25 pencerede 3 donma (>250 ms), en kötü 1,37 sn; ikinci koşu 2 donma, en kötü 1,29 sn; UI %96–98 takılma.
- fix4: 26 pencerede 0 donma, en kötü 50 ms; UI %73.
- fix5: iki koşuda da 26/26 pencerede 0 donma, en kötü 50 ms; UI %60–63.
- Hiç dokunmadan 1,5 dk: 0 donma → donma yayından değil, UI/CPU yükünden (oynatma/çözme thread'leri aç kalıyor). Bir kez 3 sn'lik donma da yakalandı (eski sürüm).

Diğer: soğuk açılış 751 ms; tam ekranda zap ~1,7 sn'de yeni decoder; 20 hızlı zap sadece 3 decoder açtı (latest-wins çalışıyor); tam ekranda UI akıcı (%7–9).

## Testler
- 3. tur: tam paket **590/590 geçti** (yeni zap-dönüş testi dahil).
- Tam paket 589 test. 1. turda 2 kararsız test vardı (yük altında başarısız, izole geçiyordu); 2. turda nedenleri bulundu ve testler sağlamlaştırıldı (#13). Sonrasında iki test 2'şer kez izole geçti; tam paket son koşuda yalnız XtreamClientTest takılmıştı → düzeltme sonrası tam paket **tekrar koşulmadı**, sonraki oturumda bir kez koş.
- `lintDebug`: **0 hata**, 108 uyarı (45 UnusedResources, 41 bağımlılık sürümü, ikon vb.); değiştirilen kodda yeni uyarı yok.

## Kalan işler / sonraki adımlar
1. ~~Tam test paketini tekrar koş~~ → 3. turda koşuldu: **590/590 geçti**.
2. ~~Tam ekran zap sonrası dönüş~~ → 3. turda yapıldı (aşağıda).
3. Panel: "Tümü" seçilince tüm playlist + EPG yükleniyor; `refreshSessionContext` her zapta tüm grubu ve tüm grup sayımlarını çekiyor.
4. Canlı TV listesinde kalan maliyet: a11y taraması (Compose davranışı, Monet servisi), satır başı animasyonlar + graphicsLayer, LazyColumn prefetch. Medyan 44 ms → hedef 16–33 ms.
5. EPG ayrıştırması hâlâ ~2,5 dk (XML + `normalizeXmltvTime` %21); `hasCurrentEpgMatches` eşleşme yoksa her Canlı TV açılışında tüm kanalları tarayıp EPG'yi yeniden indiriyor (bu hesapta eşleşme var, tetiklenmedi).
6. Video donmasına karşı ek önlem: kaydırma sırasında oynatma thread önceliği / ExoPlayer `setVideoFrameMetadataListener` ile drop izleme, inline önizlemede daha düşük çözünürlük vb. düşünülebilir.
7. "TRT Spor RAW" gibi bazı kanallarda ilk aday format "ses var görüntü yok" sonrası 3,6 sn içinde yedek formata geçiyor (Release+Init); istenirse aday zaman aşımı/tercih edilen format incelenmeli.
8. Monet a11y servisinin etkisini kullanıcıya not et (servis kapalı olunca liste takılması yarıya iniyor).
9. Değişiklikleri gözden geçirip commit et (ör. `perf: fix O(n²) catalog claim, memoize EPG keys, collapse TV semantics, restore Live position`).

## 3. tur (fix8, patch `build/claude-perf-2026-11-06-part3.patch`, repoya uygulandı)
| # | Sorun | Çözüm | Dosya |
|---|---|---|---|
| 14 | Tam ekranda zap yapıp Geri'ye basınca ilk açılan kanala dönülüyor ve o kanal yeniden başlatılıyordu (tek bağlantılı hesapta yeni bağlantı). | Dönüş handoff'u artık `returnedContentId` taşıyor (yalnız canlı, catchup yok). Canlı TV ekranı bu kanalı benimsiyor: odak ve önizleme o kanalda, akış yeniden başlamadan devralınıyor. | `PlayerManager.kt`, `PlayerViewModel.kt`, `LiveTvScreen.kt`, `PlayerManagerRaceTest.kt` (yeni test) |
| 15 | Detay ve dizi bölümleri ekranında arkada büyük splash logosu belirgin görünüyordu (pencere arka planı = splash drawable). | İlk çizimden sonra pencere arka planı düz siyaha çevriliyor; detay kökü opak. | `MainActivity.kt` (`replaceSplashWindowBackgroundAfterFirstDraw`) |
| 16 | Detay ekranı sade görünüyordu. | Premium yerleşim: sağ üstte kırpılmış backdrop + yatay/dikey scrim (offscreen önbellekli katman, 1280×720 decode, crossfade yok), FİLM/DİZİ üst yazısı, puan/yıl/süre/sezon/bölüm hapları, türler, 640 dp özet, yönetmen/oyuncular, sağda poster kartı. Bölümler: numara rozetli, özetli, süre/"Devam" etiketli, ilerleme çubuklu opak kartlar. | `DetailScreen.kt`, `strings.xml` (tr/en/varsayılan) |

Ölçümler (TV, gfxinfo, odak gezintisi):
- Dizi detayı: eski %21–25 / medyan 31 ms → **%14–16 / 25–32 ms** (ilk premium denemesi %56–64 / 69 ms'ye çıkmıştı; backdrop alanı küçültülüp katman önbelleğe alınınca düştü).
- Film detayı: **%6–8 / medyan 20 ms**.
- Zap dönüşü: Ulusal Mozaik → tam ekran → 2× CH+ → TRT 1 HD → Geri: odak ve önizleme TRT 1 HD'de, yeni `ExoPlayerImpl: Init` ya da decoder ayırma yok.

Cihaz notu: TV'de **Yüksek kontrastlı metin** açık (`high_text_contrast_enabled=1`). Bu yüzden renkli yazılar (ör. kırmızı "DİZİ") beyaz ve siyah çerçeveli görünüyor; uygulama hatası değil. Monet launcher'ın erişilebilirlik servisi de açık; liste performansını belirgin düşürüyor.

## 4. tur — TV odak (D-pad) hataları (fix10, patch `build/claude-focus-2026-11-06.patch`, repoya uygulandı)
| # | Sorun | Neden | Çözüm | Dosya |
|---|---|---|---|---|
| 17 | Ana sayfa (ve Filmler/Diziler ızgaraları): bir kartta SOL sonra AŞAĞI → alt satıra inmek yerine aynı satırda yandaki karta atlıyor. | Kartlar alt yazı (tür/yıl) olup olmamasına göre farklı yükseklikte. Odaklı kart `graphicsLayer` ile büyütüldüğü için odak çerçevesi yukarı kayıyor; daha uzun komşu kart 2D odak aramasında "aşağıda" sayılıyor ve alt satırdan daha yakın olduğu için seçiliyor. | `CompactTwoLineCardText` ikinci satırın yerini her zaman ayırıyor, böylece aynı satırdaki kartlar eşit yükseklikte. | `ui/components/a2/A2Cards.kt` |
| 18 | Canlı TV / Filmler / Diziler: kanaldan/karttan SOL ile kategori rayına dönünce seçili kategoriye değil, yanındaki kategoriye gidiyor; menüden SAĞ ile dönüşte de rastgele bir kategoriye. | Ray, girişte varsayılan "en yakın öğe" aramasını kullanıyordu. | `TvCategoryPanel` `onEnter` (Sol/Sağ/Enter) odağı seçili kategoriye yönlendiriyor (`TvSelectedCategoryFocus`, seçili öğe composed ise). | `ui/components/TvCategoryComponents.kt` |

Cihazda doğrulandı: ana sayfada SOL→AŞAĞI diziler satırına iniyor; Canlı TV'de TR Haber seçiliyken kanaldan SOL → TR Haber, menüden SAĞ → TR Haber; Diziler'de ızgaradan SOL → seçili kategori. Tam test paketi 590/590.

Sol menünün TV'de kesik görünmesi: TV, HDMI'ye bağlı 2013 model bir LG; görüntüyü kenarlardan ~%2 kırpıyor (overscan). Kullanıcı kararı: uygulamada genel düzen değiştirilmeyecek; çözüm TV'nin görüntü oranı ayarı ("Sadece Tarama / Just Scan"). Menü 10 öğe + çıkışla dikeyde sığmadığı için kayıyor ve alt sıradaki bir ekrandayken Ana Sayfa ikonu yukarıda kalıyor (ayrı, ileride değerlendirilebilir).

## 5. tur — Oyuncu fotoğrafları + Fragman (fix15, patch `build/claude-cast-trailer-2026-11-06.patch`, repoya uygulandı)
| # | Ne | Nasıl | Dosya |
|---|---|---|---|
| 19 | Detayda oyuncu şeridi (yuvarlak fotoğraf, isim, rol). | TMDB `credits.cast` zaten geliyordu ama yalnız isimler saklanıyordu. `CastMember` (isim, rol, w185 fotoğraf URL'si) JSON olarak `metadata_cache.castProfiles` sütununda. DB 10→11 (`ALTER TABLE ... ADD COLUMN castProfiles TEXT NOT NULL DEFAULT ''`), şema `11.json`. Fotoğrafsız eski önbellek satırları bir kez yenilenir. Şerit: LazyRow, fotoğraf ekrandaki boyutunda decode, crossfade yok, fotoğrafsız oyuncuya baş harf. Film: hero altında; dizi: bölümlerin altında. Fotoğraf yoksa eski isim listesi gösterilir. | `metadata/CastMember.kt` (yeni), `MetadataProvider.kt`, `Entities.kt`, `IdealPlayerDatabase.kt`, `DatabaseModule.kt`, `DetailScreen.kt` |
| 20 | Fragman butonu. | Hata: TV detayı `DetailActionButtons`'a fragman linkini hiç geçirmiyordu, buton TV'de hiç görünmüyordu. Artık "Oynat"ın yanında etiketli "Fragman" butonu. Açma sırası: YouTube TV → YouTube → SmartTube → TizenTube → linki açabilen herhangi bir uygulama; hiçbiri yoksa kısa uyarı. | `DetailScreen.kt` (`openTrailer`), `strings.xml` (`detail_trailer_unavailable`) |

Testler: yeni `CastMemberTest` (2) + `migration_10_11_...`; tam paket 593 (1 başarısızlık yeni testte `cast` SQL anahtar kelimesiydi, düzeltildi; ilgili sınıflar yeniden koşuldu ve geçti).

TV'de doğrulandı (0000 Kilometre, #Etkileyici):
- Gerçek veritabanı 10→11 geçişi sorunsuz (üstüne kurulum, veri korunarak).
- Film detayı: 9 oyuncu (2'si baş harfli), Fragman butonu; buton bölgesinde gezinme %8–10 / 21 ms (önce %6–8 / 20 ms); oyuncu şeridinde gezinme %17 / 22 ms.
- Dizi detayı: oyuncular bölümlerin altında; şeritte gezinme %17–22 / 29–31 ms.
- Fragman: TizenTube'da açıldı ve oynadı (media session PLAYING). Bu TV'de resmi YouTube devre dışı; genel linkle açınca varsayılan "Downloader" uygulamasına gidiyordu, paket öncelik listesi bu yüzden eklendi.
- Not: Bölüm satırında gezinme (oyuncu şeridi olmayan dizide de) %25–42 / 36–44 ms; bu eskiden beri var, bu değişiklikle ilgili değil. İleride iyileştirilebilir.

Önemli: Önceki turlardaki test APK'larında TMDB anahtarı yoktu (bulut kopyasında `local.properties` boş), metadata sadece veritabanındaki eski veriden geliyordu. 5. turda yalnız `TMDB_API_KEY` satırı ekrana yazdırılmadan bulut kopyasına alındı; geçici dosya boşaltıldı. Test sırasında yanlışlıkla 0000 Kilometre ~2 sn oynatıldı, bu yüzden detayda "Devam Et" görünüyor.

## 6. tur (7 Kasım 2026) — "Önizlemeden tam ekrana geçince ses var, görüntü donuk" (fix16, commit edilmedi)
Kullanıcı bildirimi: TRT 1 FHD, NOW FHD gibi kanallarda önizlemeden tam ekrana geçince ses çalıyor, görüntü donuyor. ADB bu turda `192.168.1.57:5555`.

Ölçüm yöntemi: ekran görüntüsü video katmanını yakalayamıyor (korumalı yüzey, siyah çıkıyor). Bunun yerine `dumpsys SurfaceFlinger --latency` ile tam ekran video katmanına giden son karenin yaşı ve kare boşlukları ölçüldü.

Bulgular:
- Önizleme 3+ sn oturduktan sonra tam ekrana geçiş: 10/10 sorunsuz.
- Kanal değiştirip hemen (≤0,6 sn) tam ekrana geçiş: 6–8 denemede 1'inde görüntü kalıcı donuk (8. saniyede son kare 7–8 sn eski), ses çalıyor.
- Teşhis sürümleriyle (diag16–19: çözücü sayaçları, Media3 `EventLogger`, devir kararları) iki mekanizma görüldü:
  1. **Amlogic çözücü kilitlenmesi (asıl neden):** Kesintisiz devirde, ağ hatası yokken, yeni yüzeye geçtikten ~0,7 sn sonra `c2.amlogic.avc.decoder` girdi almayı ve kare üretmeyi bırakıyor (`queuedInputBufferCount` ve `renderedOutputBufferCount` donuyor). Ses arabellekten çalmaya devam ediyor.
  2. **Sağlayıcının tek bağlantı sınırı (tetikleyici):** Hızlı kanal değişiminde önceki oturum sunucuda henüz düşmediği için yeni kanalın istekleri HTTP 406 / 503 alıyor. Canlı yayınlar Auto ayarında HLS (m3u8) açılıyor; MPEG-TS'de de yeni bağlantı ~5 sn bekletilebiliyor. Bu kısım sağlayıcı tarafında, uygulamadan tamamen çözülemez.
- Hipotez olarak elenenler: kare hızı eşleştirme (canlıda yalnız seamless), uygulama içi seek (motor seek çağrısı yok), liste gezintisinin bağlantı açması (önizleme yalnız OK ile başlıyor).

Düzeltme: `VideoOutputWatchdog` (yeni) + `ExoPlayerEngine.observeVideoOutput`. Oynatma sürerken saat ilerliyor ama 1,5 sn yeni video karesi çıkmıyorsa, video izi kısa süre kapatılıp açılarak çözücü mevcut yüzeyde yeniden kuruluyor. Yüzey ya da yayın başına en fazla 2 deneme; geri saat sıçramasında ölçüm baştan başlıyor; 5 fps altı (radyo/sabit görüntü) izlenmiyor. Kurtarma bazen ~0,5 sn yeniden arabelleğe alıyor.

Doğrulama (fix16, Auto/HLS, kanal değiştir + hemen tam ekran, 14 deneme): 9. saniyede kalıcı donma 0/14 (önce 6–8'de 1). 2 denemede 3,9–4,5 sn'lik geçici takılma, ardından kendiliğinden düzeldi. Birim testleri: `VideoOutputWatchdogTest` (6), tam paket 599/599.

Açık kalanlar: kurtarma süresini kısaltmak (tespit eşiği / yeniden arabelleğe alma); 406/503 için sağlayıcı oturumu düşene kadar akıllı bekleme; TS/HLS tercihinin bu panelde etkisi.

## Yeniden kurulum notları (sonraki oturum için)
- Cihaz VM'inde adb: `$HOME/platform-tools/adb` (oturuma özel, yeniden indir: dl.google.com platform-tools). Yardımcı fonksiyonlar `$HOME/t.sh` idi (oturuma özel): `golive`, `scroll`, `vstat`, `stress`.
- Derleme için Android SDK + JDK 21 + 7 GB RAM gerekiyor; cihaz VM'i (3 GB, 180 sn sınır) yetmiyor, bulut kopyası kullanıldı.
- Not: `local.properties` içindeki anahtarlar/şifreler hiçbir dosyaya yazılmadı.
