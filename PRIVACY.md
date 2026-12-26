# Ideal Player Gizlilik Politikası / Ideal Player Privacy Policy

- Uygulama / App: **Ideal Player**
- Paket adı / Package name: `com.idealplayer.app`
- Uygulama işletmecisi / App operator: **MezSoft**
- Yürürlük tarihi / Effective date: **24 Temmuz 2026 / July 24, 2026**
- Son güncelleme / Last updated: **26 Aralık 2026 / December 26, 2026**
- Herkese açık sürüm / Public version: <https://idealplayer.netlify.app/privacy>
- Gizlilik iletişimi / Privacy contact: <idealplayer.support@gmail.com>

## Türkçe

### 1. Kapsam ve uygulamanın amacı

Bu politika, MezSoft tarafından sunulan **Ideal Player** Android uygulaması için geçerlidir.
Ideal Player bir medya oynatıcısıdır; herhangi bir kanal, abonelik, oynatma listesi, yayın hizmeti
veya başka medya içeriği sağlamaz. Uygulamada kullanılan kaynakları kullanıcı ekler ve bu kaynaklara
erişim hakkından kullanıcı sorumludur.

### 2. Cihazınızda tutulan bilgiler

Uygulama şunları Android uygulama özel depolama alanında saklayabilir:

- oynatma listesi URL’leri ve seçilen yerel dosyaların Android belge URI’leri;
- Xtream sunucu adresleri, kullanıcı adları ve parolalar;
- EPG/XMLTV adresleri;
- favoriler, izleme geçmişi, devam et kayıtları ve oynatma konumları;
- uygulama, oynatıcı, dil ve EPG tercihleri ile önbelleğe alınmış metadata;
- ebeveyn denetimi ayarları ve izin verilen kategori listesi.

Ebeveyn PIN’i açık metin olarak saklanmaz. Rastgele salt ile PBKDF2 özeti oluşturulur; bu özet
Android Keystore anahtarıyla şifrelenerek diğer ebeveyn ayarlarıyla birlikte uygulamaya özel
tercihlerde tutulur. Bu, uygulamanın tüm yerel veritabanının ayrıca şifrelendiği anlamına gelmez.

Android TV cihazlarında, ayarlardan kapatılabilen "İzlemeye devam et" özelliği yarım kalan film ve
bölümlerin adını, kısa açıklamasını, izleme konumunu ve kimlik bilgisi içermeyen afiş adresini sistemin
ana ekranına (Android TV "Sıradaki" satırı) iletir. Ebeveyn kilidi açıkken bu kartlar kaldırılır ve
yenisi eklenmez; canlı kanallar ve yayın adresleri hiçbir zaman iletilmez.

Uygulama beklenmedik biçimde kapanırsa zamanı, uygulama sürümü ve hatanın türü yalnızca cihazda
tutulur (en fazla beş kayıt). Hata mesajı, yayın adresi veya hesap bilgisi yazılmaz. Bu bilgi hiçbir
yere gönderilmez; Ayarlar’daki “Destek Bilgisi” ekranından görülebilir ve paylaşmak kullanıcıya bağlıdır.

Ideal Player, Android cloud backup ve cihazlar arası aktarımı kapatır. Android uygulama korumaları
normal kullanımda diğer uygulamaların erişimini sınırlar; root edilmiş veya güvenliği bozulmuş bir
cihaz bu korumayı zayıflatabilir.

### 3. Ağ bağlantıları ve üçüncü taraflar

İlgili özellik kullanıldığında uygulama şunlara ağ isteği gönderebilir:

- kullanıcının eklediği oynatma listesi, Xtream, yayın, görsel ve XMLTV/EPG sunucuları;
- dağıtımda TMDB API anahtarı etkinse metadata için TMDB API’si ve görsel sunucuları;
- isteğe bağlı Connected Ideal Player eşleştirme hizmeti.

Sesli arama kullanıldığında konuşma, cihazın kendi konuşma tanıma hizmeti (çoğu cihazda Google)
tarafından işlenir ve bu hizmet sesi kendi sunucularına gönderebilir. Ideal Player sesi almaz veya
kaydetmez, yalnızca hizmetin döndürdüğü metni kullanır.

Listelenen sunucular internet bağlantısının doğal sonucu olarak IP adresi gibi standart teknik bağlantı
bilgilerini görebilir ve kendi gizlilik koşullarına göre işleyebilir. Kullanıcı tarafından eklenen
bir kaynak `http://` kullanıyorsa o kaynakla trafik aktarım sırasında şifrelenmeyebilir. Mümkün
olduğunda güvenilir `https://` adresleri kullanılmalıdır.

TMDB metadata özelliği etkinse içerik başlığı, yıl, dil, içerik türü veya mevcut TMDB kimliği gibi
arama bilgileri TMDB’ye gönderilebilir. Dönen başlık, açıklama ve görsel bağlantıları uygulamada
önbelleğe alınabilir. Ideal Player, TMDB tarafından işletilmez veya desteklenmez.

### 4. Connected Ideal Player

Connected Ideal Player, kullanıcının telefondaki web formundan TV’ye kaynak bilgisi göndermesini
sağlayan isteğe bağlı bir özelliktir. Kurulum verileri (oynatma listesi URL’si, Xtream sunucu
adresi, kullanıcı adı, parola, EPG adresi, tercihler ve seçilirse yerel M3U dosyası içeriği)
telefon ile TV arasında **uçtan uca şifrelenir** (ECDH P-256, HKDF-SHA256 ve AES-256-GCM).

Netlify üzerinde barındırılan aktarım sunucusu yalnızca geçici **şifreli veriyi** saklar; kaynak
bilgilerini okuyamaz. Ideal Player’ın sunucu kodu kurulum gövdelerini, anahtarları, eşleştirme
kodlarını ve şifreli paketleri loglamaz. Barındırma sağlayıcısı Netlify, her web sunucusunda olduğu
gibi IP adresi, istek zamanı ve geçici eşleştirme kodunu içeren istek adresi gibi teknik kayıtları
kendi koşullarına göre kısa süre tutabilir. TV veriyi alıp onayladıktan veya iptal ettikten sonra
kayıt silinir; tamamlanmayan oturumlar 10 dakika sonra geçersiz olur ve 15 dakikada bir çalışan
temizlikle, genellikle oturum açıldıktan sonraki 25 dakika içinde silinir. Eşleştirme verileri reklam, analiz veya profil oluşturma amacıyla kullanılmaz.

### 5. Reklam, analiz, satış ve güncellemeler

Uygulamada reklam SDK’sı veya analytics SDK’sı bulunmaz. Ideal Player kişisel verileri satmaz.
Google Play üzerinden dağıtılan `release` sürümünde uygulama içinden APK indiren veya kuran bir
güncelleyici bulunmaz; güncellemeler Google Play üzerinden sağlanır.

### 6. Saklama, silme ve seçimler

Yerel bilgiler, kullanıcı ilgili oynatma listesini, favoriyi veya izleme geçmişini silene ya da
uygulamayı kaldırana kadar cihazda kalabilir. Ayarlar ekranından izleme geçmişi temizlenebilir;
oynatma listeleri ve favoriler uygulama içinden silinebilir. Uygulamanın kaldırılması Android’in
uygulamaya özel yerel verilerini siler. Yedekleme ve cihaz aktarımı kapalı olduğundan Ideal Player
bu verileri yeni cihaza otomatik taşımaz.

Connected Ideal Player kayıtları yukarıdaki kısa süreli kurallara tabidir. Kullanıcının seçtiği
üçüncü taraf sunucuların kendi saklama ve silme kuralları için ilgili hizmete başvurulmalıdır.

### 7. KVKK kapsamında bilgilendirme

**Veri sorumlusu:** 6698 sayılı Kişisel Verilerin Korunması Kanunu ("KVKK") kapsamında veri sorumlusu MezSoft'tur. İletişim: <idealplayer.support@gmail.com>.

**İşleme amaçları ve hukuki sebep:** Oynatma listesi, hesap ve tercih bilgileri yalnızca cihazınızda, uygulamanın çalışması için tutulur ve MezSoft'a iletilmez. İsteğe bağlı Connected Ideal Player eşleştirmesinde uçtan uca şifreli kurulum verisi yalnızca aktarımı tamamlamak için kısa süreli işlenir. Bu işleme, talep ettiğiniz hizmetin sunulması için zorunlu olması (KVKK md. 5/2-c) ve meşru menfaat (KVKK md. 5/2-f) hukuki sebeplerine dayanır. Reklam, analiz, profilleme veya veri satışı yapılmaz.

**Yurt dışına aktarım:** Eşleştirme sunucusu Netlify (ABD merkezli) altyapısında çalışır; isteğe bağlı film ve dizi bilgileri TMDB'den alınabilir. Bu özellikleri kullandığınızda IP adresi gibi bağlantı verileri yurt dışındaki sunuculara ulaşabilir. Eşleştirme verisinin içeriği uçtan uca şifrelidir ve sunucu tarafından okunamaz. Bu özellikleri kullanmadan uygulamayı kullanmaya devam edebilirsiniz.

**Haklarınız (KVKK md. 11):** Kişisel verilerinizin işlenip işlenmediğini öğrenme, buna ilişkin bilgi talep etme, işleme amacını ve amaca uygun kullanılıp kullanılmadığını öğrenme, aktarıldığı üçüncü kişileri bilme, eksik veya yanlış işlenmişse düzeltilmesini, silinmesini veya yok edilmesini isteme, otomatik sistemlerle analiz sonucu aleyhinize bir sonuca itiraz etme ve kanuna aykırı işleme nedeniyle zararın giderilmesini talep etme haklarına sahipsiniz. Başvurularınızı <idealplayer.support@gmail.com> adresine iletebilirsiniz; başvurular en geç 30 gün içinde ücretsiz olarak yanıtlanır.

### 8. Değişiklikler ve iletişim

Uygulamanın işlevleri veya hukuki gereksinimler değişirse politika güncellenebilir. Güncel sürüm
herkese açık sayfada yayımlanır ve son güncelleme tarihi değiştirilir. Gizlilikle ilgili sorular
için <idealplayer.support@gmail.com> adresine yazabilirsiniz.

## English

### 1. Scope and purpose of the app

This policy applies to the **Ideal Player** Android application provided by MezSoft.
Ideal Player is a media player. It does not provide any channels, subscriptions, playlists,
streaming services, or other media content. Users add their own sources and are responsible for
having the right to access them.

### 2. Information kept on your device

The app may store the following in Android app-private storage:

- playlist URLs and Android document URIs for local files selected by the user;
- Xtream server addresses, usernames, and passwords;
- EPG/XMLTV addresses;
- favorites, watch history, continue-watching entries, and playback positions;
- app, player, language, and EPG preferences and cached metadata;
- parental-control settings and the list of allowed categories.

The parental PIN is not stored as plain text. It is converted to a PBKDF2 hash with a random salt,
and that hash is encrypted with an Android Keystore key before it is saved in the app’s private
preferences, next to the other parental-control settings. This does not mean that the app’s entire
local database is separately encrypted.

On Android TV, the "Continue watching" feature (can be turned off in settings) shares the title, a
short description, the playback position and a credential-free poster address of unfinished movies
and episodes with the system home screen ("Watch Next" row). While a parental lock is active these
cards are removed and no new ones are added; live channels and stream addresses are never shared.

If the app closes unexpectedly, the time, app version and type of error are kept on the device only (at
most five entries). Error messages, stream addresses and account details are not recorded. Nothing is
sent anywhere; the entries can be viewed under “Support Information” in Settings, and sharing them is
up to the user.

Ideal Player disables Android cloud backup and device-to-device transfer. Android’s app sandbox
limits access by other apps during normal operation, but a rooted or otherwise compromised device
can weaken that protection.

### 3. Network connections and third parties

When the relevant feature is used, the app may make network requests to:

- playlist, Xtream, stream, image, and XMLTV/EPG servers added by the user;
- the TMDB API and image servers for metadata if the distribution has a TMDB API key enabled;
- the optional Connected Ideal Player pairing service.

When voice search is used, speech is processed by the device’s own speech recognition service (Google
on most devices), which may send the audio to its servers. Ideal Player does not receive or record
the audio; it only uses the text the service returns.

The servers listed above can receive standard technical connection information, such as an IP address, as a
necessary part of an internet request and may process it under their own terms. If a source added
by the user uses `http://`, traffic to that source may not be encrypted in transit. A trusted
`https://` address should be used whenever possible.

If TMDB metadata is enabled, search details such as a content title, year, language, content type,
or an existing TMDB identifier may be sent to TMDB. Titles, descriptions, and image links returned
by TMDB may be cached in the app. Ideal Player is not operated or endorsed by TMDB.

### 4. Connected Ideal Player

Connected Ideal Player is an optional feature for sending source details from a phone web form to
a TV. Setup data (playlist URL, Xtream server address, username and password, EPG address,
preferences, and any selected local M3U file content) is **end-to-end encrypted** between the phone
and the TV (ECDH P-256, HKDF-SHA256, and AES-256-GCM).

The relay server hosted on Netlify stores only temporary **ciphertext** and cannot read your source
details. Ideal Player’s server code does not log request bodies, keys, pairing codes, claims, or
encrypted envelopes. Like any web host, Netlify may keep short-lived technical records under its own
terms, such as the IP address, the time, and the request address, which contains the temporary
pairing code. Data is deleted after the TV retrieves and acknowledges or cancels it. Unfinished
sessions expire after 10 minutes and are removed by a cleanup that runs every 15 minutes, normally
within 25 minutes of being opened. Pairing data is never used for advertising, analytics, or profiling.

### 5. Advertising, analytics, sale, and updates

The app does not include an advertising SDK or analytics SDK. Ideal Player does not sell personal
data. The Google Play `release` version does not include an in-app updater that downloads or
installs APK files; updates are provided through Google Play.

### 6. Retention, deletion, and choices

Local information may remain on the device until the user deletes the relevant playlist, favorite,
or watch history, or uninstalls the app. Watch history can be cleared in Settings; playlists and
favorites can be deleted in the app. Uninstalling the app removes its app-private local data through
Android. Because backup and device transfer are disabled, Ideal Player does not automatically move
this data to a new device.

Connected Ideal Player records follow the short retention rules above. For retention or deletion by
a third-party server selected by the user, the user must contact that service under its own policy.

### 7. Information under Turkish data protection law (KVKK)

**Data controller:** Under Turkish Law No. 6698 on the Protection of Personal Data ("KVKK"), the data controller is MezSoft. Contact: <idealplayer.support@gmail.com>.

**Purposes and legal basis:** Playlists, account details, and preferences are kept only on your device so the app can work, and are not sent to MezSoft. With the optional Connected Ideal Player pairing, end-to-end encrypted setup data is processed only briefly to complete the transfer. This processing is necessary to provide the service you request (KVKK Art. 5/2-c) and relies on legitimate interest (KVKK Art. 5/2-f). There is no advertising, analytics, profiling, or sale of data.

**International transfers:** The pairing relay runs on Netlify (US-based) infrastructure, and optional movie and series metadata may come from TMDB. When you use these features, connection data such as your IP address may reach servers outside Turkey. Pairing content is end-to-end encrypted and cannot be read by the server. You can keep using the app without these features.

**Your rights (KVKK Art. 11):** You may ask whether your personal data is processed, request information about it, learn the purpose of processing and whether it is used accordingly, know the third parties it is transferred to, request correction, deletion, or destruction, object to a result against you produced solely by automated analysis, and claim compensation for unlawful processing. Send requests to <idealplayer.support@gmail.com>; they are answered free of charge within 30 days.

### 8. Changes and contact

This policy may be updated when the app’s functionality or legal requirements change. The current
version will be published on the public page and the last-updated date will be revised. For privacy
questions, email <idealplayer.support@gmail.com>.
